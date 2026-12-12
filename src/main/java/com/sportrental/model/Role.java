package com.sportrental.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Роль пользователя. В системе три роли: клиент, сотрудник пункта, администратор.
 */
@Entity
@Table(name = "roles")
public class Role {

    /** Название роли клиента. Клиент бронирует инвентарь и видит только свои аренды. */
    public static final String CLIENT = "CLIENT";
    /** Название роли сотрудника пункта. Сотрудник оформляет, выдает и принимает аренды и ведет каталог. */
    public static final String STAFF = "STAFF";
    /** Название роли администратора. Администратор управляет учетными записями и видит всю статистику. */
    public static final String ADMIN = "ADMIN";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 30)
    private String name;

    /** Создает роль без названия. Название задается отдельно методом setName. */
    public Role() {
    }

    /**
     * Создает роль с заданным названием.
     *
     * @param name техническое название роли, до 30 символов
     */
    public Role(String name) {
        this.name = name;
    }

    /**
     * Возвращает идентификатор роли.
     *
     * @return идентификатор роли или null, если роль еще не сохранена
     */
    public Long getId() {
        return id;
    }

    /**
     * Возвращает техническое название роли, например ADMIN. По нему учетная запись проверяет свою роль.
     *
     * @return техническое название роли, до 30 символов; null у роли без названия
     */
    public String getName() {
        return name;
    }

    /**
     * Задает техническое название роли.
     *
     * @param name новое название роли, до 30 символов
     */
    public void setName(String name) {
        this.name = name;
    }

    /**
     * Название права для Spring Security, например ROLE_ADMIN.
     *
     * @return строка ROLE_ с добавленным названием роли, например ROLE_ADMIN
     */
    public String getAuthority() {
        return "ROLE_" + name;
    }

    /**
     * Название роли по-русски для меню и таблиц.
     *
     * @return русское название роли «Клиент», «Сотрудник» или «Администратор»; для другой роли ее техническое
     *          название
     */
    public String getLabel() {
        return switch (name) {
            case CLIENT -> "Клиент";
            case STAFF -> "Сотрудник";
            case ADMIN -> "Администратор";
            default -> name;
        };
    }

    @Override
    public String toString() {
        return "Role{id=" + id + ", name='" + name + "'}";
    }

}
