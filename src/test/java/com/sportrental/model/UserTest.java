package com.sportrental.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.sportrental.testsupport.Fixtures.customer;
import static com.sportrental.testsupport.Fixtures.role;
import static com.sportrental.testsupport.Fixtures.user;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Проверка учетной записи: включена по умолчанию, роль сравнивается по названию. */
class UserTest {

    /** Новая запись включена, вид каталога не выбран. */
    @Test
    @DisplayName("новая запись включена, вид каталога не выбран")
    void defaults() {
        User user = new User();
        assertNull(user.getId());
        assertNull(user.getLogin());
        assertNull(user.getPasswordHash());
        assertNull(user.getRole());
        assertNull(user.getCustomer());
        assertNull(user.getFullName());
        assertNull(user.getCatalogView());
        assertTrue(user.isEnabled());
        assertFalse(user.hasRole(Role.CLIENT));
        assertEquals("User{id=null, login='null', role=null}", user.toString());
    }

    /** Поля записи сохраняются и читаются. */
    @Test
    @DisplayName("поля записи сохраняются и читаются")
    void fields() {
        Role staff = role(Role.STAFF);
        Customer ivanov = customer(5L, "Иванов Пётр Сергеевич");
        User user = new User();
        user.setLogin("worker");
        user.setPasswordHash("hash");
        user.setRole(staff);
        user.setCustomer(ivanov);
        user.setFullName("Соколов Андрей");
        user.setCatalogView(User.VIEW_TABLE);
        user.setEnabled(false);

        assertEquals("worker", user.getLogin());
        assertEquals("hash", user.getPasswordHash());
        assertSame(staff, user.getRole());
        assertSame(ivanov, user.getCustomer());
        assertEquals("Соколов Андрей", user.getFullName());
        assertEquals(User.VIEW_TABLE, user.getCatalogView());
        assertFalse(user.isEnabled());
        assertEquals("User{id=null, login='worker', role=STAFF}", user.toString());
    }

    /** Роль сравнивается по названию, а не по объекту. */
    @Test
    @DisplayName("роль сравнивается по названию, а не по объекту")
    void hasRole() {
        User user = user(3L, "client", role(Role.CLIENT), null);
        assertTrue(user.hasRole(Role.CLIENT));
        assertFalse(user.hasRole(Role.STAFF));
        assertFalse(user.hasRole("client"));

        // вторая запись той же роли — другой объект, роль та же
        user.setRole(new Role(Role.CLIENT));
        assertTrue(user.hasRole(Role.CLIENT));

        user.setRole(null);
        assertFalse(user.hasRole(Role.CLIENT));
        assertEquals("User{id=3, login='client', role=null}", user.toString());
    }

    /** Виды каталога — плитка и таблица. */
    @Test
    @DisplayName("виды каталога — плитка и таблица")
    void views() {
        assertEquals("tiles", User.VIEW_TILES);
        assertEquals("table", User.VIEW_TABLE);
    }

    /** Проверка роли не зависит от регистра: роль хранится заглавными буквами. */
    @Test
    @DisplayName("проверка роли не зависит от регистра: роль хранится заглавными буквами")
    void caseSensitive() {
        User user = user(1L, "admin", role(Role.ADMIN), null);
        assertTrue(user.hasRole("ADMIN"));
        assertFalse(user.hasRole("admin"));
    }

}
