package io.quarkiverse.jimmer.it.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.UUID;

import jakarta.inject.Inject;

import org.babyfish.jimmer.sql.JSqlClient;
import org.junit.jupiter.api.Test;

import io.quarkiverse.jimmer.it.config.Constant;
import io.quarkiverse.jimmer.it.entity.UserRole;
import io.quarkiverse.jimmer.it.entity.UserRoleTable;
import io.quarkus.agroal.DataSource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class UserRoleRepositoryTest {

    private static final UUID USER_ROLE_ID = UUID.fromString(Constant.USER_ROLE_ID);
    private static final String USER_ID = "9ffec3c4-2342-427c-a0ec-e22e5f2ec732";
    private static final String ROLE_ID = "2c6a06d8-8e10-49c4-88fe-7d2f05dd073b";

    @Inject
    @DataSource(Constant.DATASOURCE2)
    JSqlClient sqlClient;

    @Inject
    UserRoleJavaRepository javaRepository;

    @Inject
    @DataSource(Constant.DATASOURCE2)
    UserRoleRepository legacyRepository;

    @Test
    void namedClientReadsUuidAndSerializedProperties() {
        var table = UserRoleTable.$;
        assertSeededUserRole(sqlClient.createQuery(table)
                .where(table.id().eq(USER_ROLE_ID))
                .select(table)
                .fetchOne());
    }

    @Test
    void javaRepositoryFindsByIdUsingTheNamedSqlClient() {
        assertSeededUserRole(javaRepository.findById(USER_ROLE_ID));
    }

    @Test
    void legacyRepositoryDerivesQueriesOnTheNamedDataSource() {
        assertSeededUserRole(legacyRepository.findByUserId(USER_ID));
        assertSeededUserRole(legacyRepository.findByRoleId(ROLE_ID));
        assertSeededUserRole(legacyRepository.findByUserIdAndRoleId(USER_ID, ROLE_ID));
    }

    private static void assertSeededUserRole(UserRole role) {
        assertNotNull(role);
        assertEquals(USER_ROLE_ID, role.id());
        assertEquals(USER_ID, role.userId());
        assertEquals(ROLE_ID, role.roleId());
        assertNotNull(role.authUser());
        assertEquals("123", role.authUser().getId());
        assertEquals("", role.authUser().getPassword());
    }
}
