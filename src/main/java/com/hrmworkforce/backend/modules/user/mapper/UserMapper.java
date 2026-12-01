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

    /** avatarUrl lấy từ module employee (tài khoản không có hồ sơ thì null). */
    UserResponse toResponse(User user, String avatarUrl);

    UserDetailResponse toDetail(User user, String avatarUrl);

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
