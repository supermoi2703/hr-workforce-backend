package com.hrmworkforce.backend.modules.user.mapper;

import com.hrmworkforce.backend.modules.user.dto.UserAccount;
import com.hrmworkforce.backend.modules.user.dto.response.UserDetailResponse;
import com.hrmworkforce.backend.modules.user.dto.response.UserResponse;
import com.hrmworkforce.backend.modules.user.entity.Role;
import com.hrmworkforce.backend.modules.user.entity.User;
import org.mapstruct.Mapper;

import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

@Mapper(componentModel = "spring")
public interface UserMapper {

    UserResponse toResponse(User user);

    UserDetailResponse toDetail(User user);

    /** Ảnh chụp nội bộ cho module auth (có passwordHash — không bao giờ trả ra API). */
    UserAccount toAccount(User user);

    /** Set&lt;Role&gt; → mã role đã sắp xếp (ví dụ ["ADMIN", "HR"]). */
    default Set<String> toRoleCodes(Set<Role> roles) {
        if (roles == null) {
            return Set.of();
        }
        return roles.stream().map(Role::getCode).collect(Collectors.toCollection(TreeSet::new));
    }
}
