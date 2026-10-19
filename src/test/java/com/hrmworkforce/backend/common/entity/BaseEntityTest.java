package com.hrmworkforce.backend.common.entity;

import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestUserFactory;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BaseEntityTest extends AbstractIntegrationTest {

    @Autowired
    private TestUserFactory users;
    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void unsavedEntitiesAreOnlyEqualToThemselves() {
        User a = new User();
        User b = new User();

        assertThat(a).isEqualTo(a).isNotEqualTo(b).isNotEqualTo(null);
    }

    @Test
    void entitiesWithSameIdAreEqual() {
        UUID id = UUID.randomUUID();
        User a = new User();
        a.setId(id);
        User b = new User();
        b.setId(id);

        assertThat(a).isEqualTo(b).hasSameHashCodeAs(b);
    }

    @Test
    void hashCodeDoesNotChangeWhenIdIsAssigned() {
        User user = new User();
        Set<User> set = new HashSet<>(Set.of(user));
        int before = user.hashCode();

        user.setId(UUID.randomUUID());

        assertThat(user.hashCode()).isEqualTo(before);
        assertThat(set).contains(user); // vẫn tìm thấy trong HashSet sau khi có id
    }

    @Test
    @Transactional
    void hibernateProxyEqualsTheLoadedEntity() {
        User saved = users.create("base.proxy@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        entityManager.clear();

        User proxy = entityManager.getReference(User.class, saved.getId());
        assertThat(Hibernate.isInitialized(proxy)).isFalse();

        User loaded = entityManager.find(User.class, saved.getId());
        assertThat(proxy).isEqualTo(loaded);
        assertThat(loaded).isEqualTo(proxy);
        assertThat(proxy.hashCode()).isEqualTo(loaded.hashCode());
    }
}
