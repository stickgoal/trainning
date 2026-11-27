package me.maiz.prepare.agentscopeflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import me.maiz.prepare.agentscopeflow.domain.SysUser;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserMapper extends BaseMapper<SysUser> {
}
