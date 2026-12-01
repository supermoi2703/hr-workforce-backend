package com.hrmworkforce.backend.modules.user.mapper;

import com.hrmworkforce.backend.modules.user.dto.UserAccount;
import com.hrmworkforce.backend.modules.user.entity.Role;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Unit test cho code MapStruct sinh ra (không cần Spring). */
class UserMapperTest {

    private final UserMapper mapper = new UserMapperImpl();

    @Test
    void toAccountCopiesAllFieldsIncludingSecretsForAuthModule() {
        User user = user();

        UserAccount account = mapper.toAccount(user);

        assertThat(account.id()).isEqualTo(user.getId());
        assertThat(account.email()).isEqualTo("mapper@test.com");
        assertThat(account.displayName()).isEqualTo("Mapper Test");
        assertThat(account.passwordHash()).isEqualTo("{bcrypt}hash");
        assertThat(account.googleSub()).isEqualTo("google-sub");
        assertThat(account.status()).isEqualTo(UserStatus.ACTIVE);
        assertThat(account.roles()).containsExactly("EMPLOYEE", "HR");
        assertThat(account.toString()).doesNotContain("hash").doesNotContain("google-sub");
    }

    @Test
    void roleCodesAreSorted() {
        assertThat(mapper.toRoleCodes(Set.of(role("MANAGER"), role("ADMIN"), role("HR"))))
                .containsExactly("ADMIN", "HR", "MANAGER");
    }

    @Test
    void nullRolesBecomeEmpty() {
        assertThat(mapper.toRoleCodes(null)).isEmpty();
    }

    @Test
    void responseDoesNotExposePasswordHash() {
        assertThat(mapper.toResponse(user(), null).toString()).doesNotContain("{bcrypt}hash");
    }

    private static User user() {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail("mapper@test.com");
        user.setDisplayName("Mapper Test");
        user.setPasswordHash("{bcrypt}hash");
        user.setGoogleSub("google-sub");
        user.setStatus(UserStatus.ACTIVE);
        user.setRoles(Set.of(role("HR"), role("EMPLOYEE")));
        return user;
    }

    private static Role role(String code) {
        Role role = new Role();
        role.setId(UUID.randomUUID());
        role.setCode(code);
        return role;
    }
}
