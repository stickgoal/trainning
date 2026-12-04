package me.maiz.prepare.agentscopedemo.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import me.maiz.prepare.agentscopedemo.domain.SysUser;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserMapper extends BaseMapper<SysUser> {
}
