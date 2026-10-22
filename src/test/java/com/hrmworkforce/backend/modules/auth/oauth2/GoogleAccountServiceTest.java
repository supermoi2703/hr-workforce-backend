package com.hrmworkforce.backend.modules.auth.oauth2;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.auth.service.OtpService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.dto.UserAccount;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.RedisTestCleaner;
import com.hrmworkforce.backend.support.TestUserFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.annotation.Transactional;

import static com.hrmworkforce.backend.modules.auth.enums.OtpPurpose.ACTIVATION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Transactional
class GoogleAccountServiceTest extends AbstractIntegrationTest {

    private static final String SUB = "google-sub-123";

    @Autowired
    private GoogleAccountService googleAccountService;
    @Autowired
    private TestUserFactory userFactory;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private OtpService otpService;
    @Autowired
    private StringRedisTemplate redis;
    @Autowired
    private RedisTestCleaner redisCleaner;

    @AfterEach
    void cleanUp() {
        redisCleaner.deleteByPattern("otp:*");
    }

    @Test
    void firstLoginMatchesByEmailAndLinksGoogleSub() {
        User user = userFactory.create("g.first@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        UserAccount account = googleAccountService.resolve(SUB, "g.first@test.com", true);

        assertThat(account.id()).isEqualTo(user.getId());
        User reloaded = userRepository.findById(user.getId()).orElseThrow();
        assertThat(reloaded.getGoogleSub()).isEqualTo(SUB);
        assertThat(reloaded.getLastLoginAt()).isNotNull();
    }

    @Test
    void laterLoginMatchesBySubEvenIfGoogleEmailChanged() {
        User user = userFactory.create("g.sub@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        googleAccountService.resolve(SUB, "g.sub@test.com", true);

        UserAccount account = googleAccountService.resolve(SUB, "renamed@gmail.com", true);

        assertThat(account.id()).isEqualTo(user.getId());
    }

    @Test
    void emailMatchIsCaseInsensitive() {
        User user = userFactory.create("g.case@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        assertThat(googleAccountService.resolve(SUB, "G.Case@Test.COM", true).id()).isEqualTo(user.getId());
    }

    @Test
    void unknownEmailIsRejected() {
        assertError(() -> googleAccountService.resolve(SUB, "nobody@test.com", true), ErrorCode.ACCOUNT_NOT_FOUND);
    }

    @Test
    void unverifiedGoogleEmailIsRejected() {
        User user = userFactory.create("g.unverified@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        assertError(() -> googleAccountService.resolve(SUB, "g.unverified@test.com", false),
                ErrorCode.GOOGLE_EMAIL_NOT_VERIFIED);
        assertThat(userRepository.findById(user.getId()).orElseThrow().getGoogleSub()).isNull();
    }

    @Test
    void accountLinkedToAnotherSubIsConflict() {
        User user = userFactory.create("g.conflict@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        user.setGoogleSub("other-sub");
        userRepository.saveAndFlush(user);

        assertError(() -> googleAccountService.resolve(SUB, "g.conflict@test.com", true),
                ErrorCode.GOOGLE_ACCOUNT_CONFLICT);
    }

    @Test
    void pendingAccountIsActivatedAndActivationOtpInvalidated() {
        User user = userFactory.create("g.pending@test.com", null, UserStatus.PENDING, RoleCodes.EMPLOYEE);
        otpService.issue(ACTIVATION, user.getId(), true);

        UserAccount account = googleAccountService.resolve(SUB, "g.pending@test.com", true);

        assertThat(account.status()).isEqualTo(UserStatus.ACTIVE);
        assertThat(account.hasPassword()).isFalse();
        User reloaded = userRepository.findById(user.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(reloaded.getGoogleSub()).isEqualTo(SUB);
        assertThat(reloaded.getEmailVerifiedAt()).isNotNull();
        assertThat(redis.hasKey("otp:activation:" + user.getId())).isFalse();
    }

    @Test
    void lockedAccountIsRejected() {
        userFactory.create("g.locked@test.com", UserStatus.LOCKED, RoleCodes.EMPLOYEE);

        assertError(() -> googleAccountService.resolve(SUB, "g.locked@test.com", true), ErrorCode.ACCOUNT_LOCKED);
    }

    @Test
    void disabledAccountIsRejected() {
        userFactory.create("g.disabled@test.com", UserStatus.DISABLED, RoleCodes.EMPLOYEE);

        assertError(() -> googleAccountService.resolve(SUB, "g.disabled@test.com", true),
                ErrorCode.ACCOUNT_DISABLED);
    }

    private static void assertError(Runnable action, ErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(expected);
    }
}
