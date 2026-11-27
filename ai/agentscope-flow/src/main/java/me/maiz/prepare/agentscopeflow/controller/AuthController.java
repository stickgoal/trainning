package me.maiz.prepare.agentscopeflow.controller;

import jakarta.validation.Valid;
import me.maiz.prepare.agentscopeflow.domain.SysUser;
import me.maiz.prepare.agentscopeflow.dto.AuthResponse;
import me.maiz.prepare.agentscopeflow.dto.LoginRequest;
import me.maiz.prepare.agentscopeflow.dto.RegisterRequest;
import me.maiz.prepare.agentscopeflow.dto.UserInfo;
import me.maiz.prepare.agentscopeflow.interceptor.JwtInterceptor;
import me.maiz.prepare.agentscopeflow.mapper.UserMapper;
import me.maiz.prepare.agentscopeflow.service.AuthService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final UserMapper userMapper;

    public AuthController(AuthService authService, UserMapper userMapper) {
        this.authService = authService;
        this.userMapper = userMapper;
    }

    @PostMapping("/register")
    public ResponseEntity<Map<String, String>> register(@Valid @RequestBody RegisterRequest request) {
        authService.register(request);
        return ResponseEntity.ok(Map.of("message", "注册成功"));
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @GetMapping("/me")
    public UserInfo me(@RequestAttribute(JwtInterceptor.CURRENT_USER_ID) Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "用户不存在");
        }
        return new UserInfo(user.getId(), user.getUsername(), user.getNickname(), user.getCreatedAt());
    }
}
