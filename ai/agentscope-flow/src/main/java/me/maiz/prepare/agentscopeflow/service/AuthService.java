package me.maiz.prepare.agentscopeflow.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import me.maiz.prepare.agentscopeflow.domain.SysUser;
import me.maiz.prepare.agentscopeflow.dto.AuthResponse;
import me.maiz.prepare.agentscopeflow.dto.LoginRequest;
import me.maiz.prepare.agentscopeflow.dto.RegisterRequest;
import me.maiz.prepare.agentscopeflow.exception.AuthException;
import me.maiz.prepare.agentscopeflow.mapper.UserMapper;
import me.maiz.prepare.agentscopeflow.security.JwtTokenProvider;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@Transactional
public class AuthService {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final JwtTokenProvider jwtTokenProvider;

    public AuthService(UserMapper userMapper, JwtTokenProvider jwtTokenProvider) {
        this.userMapper = userMapper;
        this.jwtTokenProvider = jwtTokenProvider;
    }

    public void register(RegisterRequest request) {
        Long count = userMapper.selectCount(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, request.username()));
        if (count != null && count > 0) {
            throw new IllegalArgumentException("用户名已存在");
        }

        SysUser user = new SysUser();
        user.setUsername(request.username());
        user.setPassword(passwordEncoder.encode(request.password()));
        user.setNickname(request.nickname());
        user.setCreatedAt(LocalDateTime.now());
        userMapper.insert(user);
    }

    public AuthResponse login(LoginRequest request) {
        SysUser user = userMapper.selectOne(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, request.username()));
        if (user == null || !passwordEncoder.matches(request.password(), user.getPassword())) {
            throw new AuthException("用户名或密码错误");
        }

        String token = jwtTokenProvider.generateToken(user.getId(), user.getUsername());
        return new AuthResponse(token, "Bearer", jwtTokenProvider.getExpirationMs(),
                user.getId(), user.getUsername(), user.getNickname());
    }
}
