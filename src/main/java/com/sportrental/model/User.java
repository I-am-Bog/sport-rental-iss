package com.sportrental.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Учетная запись для входа в систему. Имеет одну роль и может быть связана с клиентом.
 * Пароль хранится только в виде хеша BCrypt. Логин хранится в нижнем регистре.
 */
@Entity
@Table(name = "users")
public class User {

    /** Вид каталога «плиткой». */
    public static final String VIEW_TILES = "tiles";

    /** Вид каталога «таблица». */
    public static final String VIEW_TABLE = "table";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Логин в нижнем регистре; уникальность без учета регистра обеспечивает индекс в схеме базы. */
    @Column(nullable = false, length = 50)
    private String login;

    @Column(name = "password_hash", nullable = false, length = 60)
    private String passwordHash;

    /** Роль подгружается сразу: она нужна при каждом обращении к учетной записи. */
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "role_id", nullable = false)
    private Role role;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    private Customer customer;

    /** ФИО сотрудника или администратора. У клиента имя берется из карточки клиента, поле пустое. */
    @Column(name = "full_name", length = 100)
    private String fullName;

    /** Вид каталога, выбранный пользователем (tiles или table). Пусто — вид по умолчанию для роли. */
    @Column(name = "catalog_view", length = 10)
    private String catalogView;

    @Column(nullable = false)
    private boolean enabled = true;

    /**
     * Создает пустую учетную запись, включенную по умолчанию. Логин, хеш пароля и роль задает служба учетных записей
     * перед сохранением.
     */
    public User() {
    }

    /**
     * Возвращает идентификатор учетной записи.
     *
     * @return идентификатор учетной записи или null, если запись еще не сохранена
     */
    public Long getId() {
        return id;
    }

    /**
     * Возвращает логин в нижнем регистре, например admin. В таком же виде логин хранится в базе.
     *
     * @return логин в нижнем регистре, до 50 символов; null у записи без логина
     */
    public String getLogin() {
        return login;
    }

    /**
     * Задает логин учетной записи. Служба учетных записей приводит логин к нижнему регистру до сохранения.
     *
     * @param login логин в нижнем регистре, до 50 символов
     */
    public void setLogin(String login) {
        this.login = login;
    }

    /**
     * Возвращает хеш пароля, а не сам пароль: открытый пароль нигде не хранится. Хеш создается кодировщиком BCrypt.
     *
     * @return хеш пароля BCrypt, 60 символов; null у записи без пароля
     */
    public String getPasswordHash() {
        return passwordHash;
    }

    /**
     * Задает хеш пароля, уже созданный кодировщиком. Открытый пароль в это поле не записывается.
     *
     * @param passwordHash хеш пароля BCrypt, 60 символов
     */
    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    /**
     * Возвращает роль учетной записи, от нее зависят доступные страницы и действия.
     *
     * @return роль учетной записи; null, если роль еще не задана
     */
    public Role getRole() {
        return role;
    }

    /**
     * Задает роль учетной записи. При регистрации роль всегда «клиент», сменить роль у существующей записи может
     * только администратор.
     *
     * @param role новая роль учетной записи; null не допускается, поле обязательное
     */
    public void setRole(Role role) {
        this.role = role;
    }

    /**
     * Возвращает карточку клиента, привязанную к учетной записи. Она есть только у записи с ролью клиента, у
     * сотрудника и администратора поле пусто.
     *
     * @return карточка клиента или null, если запись не связана с клиентом
     */
    public Customer getCustomer() {
        return customer;
    }

    /**
     * Задает карточку клиента для учетной записи с ролью клиента. У остальных записей значение пусто.
     *
     * @param customer карточка клиента или null у записи без клиента
     */
    public void setCustomer(Customer customer) {
        this.customer = customer;
    }

    /**
     * Возвращает фамилию, имя и отчество сотрудника или администратора. У клиента поле пусто: его имя берется из
     * карточки клиента.
     *
     * @return фамилия, имя и отчество одной строкой или null у учетной записи клиента
     */
    public String getFullName() {
        return fullName;
    }

    /**
     * Задает фамилию, имя и отчество сотрудника или администратора.
     *
     * @param fullName фамилия, имя и отчество одной строкой, до 100 символов; null у клиента
     */
    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    /**
     * Возвращает вид каталога, выбранный пользователем: плитки или таблица. Пока пользователь ничего не выбирал, поле
     * пусто и берется вид по умолчанию для роли.
     *
     * @return название вида каталога tiles или table; null, если вид не выбран
     */
    public String getCatalogView() {
        return catalogView;
    }

    /**
     * Задает вид каталога, который пользователь выбрал.
     *
     * @param catalogView название вида каталога: tiles для плиток или table для таблицы
     */
    public void setCatalogView(String catalogView) {
        this.catalogView = catalogView;
    }

    /**
     * Проверяет, включена ли учетная запись. Заблокированная запись остается в базе, но войти по ней нельзя.
     *
     * @return истина, если запись включена; ложь для заблокированной записи
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Включает или блокирует учетную запись. Запись блокируется вместе с удалением карточки клиента и включается при
     * ее восстановлении.
     *
     * @param enabled истина, чтобы включить запись; ложь, чтобы заблокировать ее
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /**
     * Проверяет, есть ли у учетной записи заданная роль. Названия ролей хранятся заглавными буквами, поэтому
     * сравнение точное, с учетом регистра букв.
     *
     * @param roleName техническое название роли, например STAFF
     * @return истина, если роль записи называется roleName; ложь, если роль другая или еще не задана
     */
    public boolean hasRole(String roleName) {
        return role != null && roleName.equals(role.getName());
    }

    @Override
    public String toString() {
        return "User{id=" + id + ", login='" + login + "', role=" + (role == null ? null : role.getName()) + "}";
    }

}
