package com.sportrental.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.sportrental.testsupport.Fixtures.role;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Проверка роли пользователя: название права для Spring Security и русское название роли. */
class RoleTest {

    /** Новая роль пустая, название задается отдельно. */
    @Test
    @DisplayName("новая роль пустая, название задается отдельно")
    void empty() {
        Role empty = new Role();
        assertNull(empty.getId());
        assertNull(empty.getName());
        assertEquals("ROLE_null", empty.getAuthority());

        empty.setName("BOSS");
        assertEquals("BOSS", empty.getName());
        assertEquals("ROLE_BOSS", empty.getAuthority());
        assertEquals("BOSS", empty.getLabel());
        assertEquals("Role{id=null, name='BOSS'}", empty.toString());
    }

    /** В системе три роли, их названия известны. */
    @Test
    @DisplayName("в системе три роли, их названия известны")
    void known() {
        assertEquals("CLIENT", Role.CLIENT);
        assertEquals("STAFF", Role.STAFF);
        assertEquals("ADMIN", Role.ADMIN);

        Role client = role(Role.CLIENT);
        assertEquals(1L, client.getId());
        assertEquals("ROLE_CLIENT", client.getAuthority());
        assertEquals("Клиент", client.getLabel());
        assertEquals("ROLE_STAFF", role(Role.STAFF).getAuthority());
        assertEquals("Сотрудник", role(Role.STAFF).getLabel());
        Role admin = role(Role.ADMIN);
        assertEquals(3L, admin.getId());
        assertEquals("ROLE_ADMIN", admin.getAuthority());
        assertEquals("Администратор", admin.getLabel());
        assertEquals("Role{id=3, name='ADMIN'}", admin.toString());
    }

    /** Неизвестная роль показывается под своим именем. */
    @Test
    @DisplayName("неизвестная роль показывается под своим именем")
    void unknown() {
        Role custom = new Role("MANAGER");
        assertEquals("ROLE_MANAGER", custom.getAuthority());
        assertEquals("MANAGER", custom.getLabel());
        assertEquals("Role{id=null, name='MANAGER'}", custom.toString());
    }

}
