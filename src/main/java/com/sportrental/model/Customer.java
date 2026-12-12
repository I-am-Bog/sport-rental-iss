package com.sportrental.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Клиент: человек, который арендует инвентарь. Имеет много аренд.
 * Карточку клиента можно удалить, только если у него нет открытых аренд; завершенные аренды
 * остаются в истории, поэтому карточка не стирается, а помечается как удаленная.
 */
@Entity
@Table(name = "customers")
public class Customer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "full_name", nullable = false, length = 100)
    private String fullName;

    @Column(nullable = false, length = 20)
    private String phone;

    @Column(length = 100)
    private String email;

    /** Карточка удалена: в новые аренды не выбирается, в списках помечается словом «(удалён)». */
    @Column(nullable = false)
    private boolean deleted = false;

    /**
     * Создает пустую карточку клиента. Обязательные фамилию, имя и отчество с телефоном задает служба базы клиентов
     * перед сохранением, карточка сразу считается действующей.
     */
    public Customer() {
    }

    /**
     * Возвращает идентификатор карточки клиента. Он не меняется при удалении и восстановлении карточки.
     *
     * @return идентификатор клиента или null, если карточка еще не сохранена
     */
    public Long getId() {
        return id;
    }

    /**
     * Возвращает фамилию, имя и отчество клиента одной строкой. По этой строке идет поиск в базе клиентов.
     *
     * @return фамилия, имя и отчество клиента, до 100 символов; null у карточки без имени
     */
    public String getFullName() {
        return fullName;
    }

    /**
     * Задает фамилию, имя и отчество клиента. Служба базы клиентов записывает значение без пробелов по краям и с
     * одинарными пробелами между словами.
     *
     * @param fullName фамилия, имя и отчество одной строкой, до 100 символов
     */
    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    /**
     * Возвращает телефон клиента. По телефону идет поиск в базе клиентов.
     *
     * @return телефон клиента, до 20 символов; null у карточки без телефона
     */
    public String getPhone() {
        return phone;
    }

    /**
     * Задает телефон клиента.
     *
     * @param phone телефон, до 20 символов, без пробелов по краям
     */
    public void setPhone(String phone) {
        this.phone = phone;
    }

    /**
     * Возвращает адрес электронной почты клиента. Почта не обязательна: если клиент ее не оставил, поле пусто.
     *
     * @return адрес электронной почты, до 100 символов, или null, если почта не указана
     */
    public String getEmail() {
        return email;
    }

    /**
     * Задает адрес электронной почты клиента.
     *
     * @param email адрес электронной почты, до 100 символов; null, если у клиента нет почты
     */
    public void setEmail(String email) {
        this.email = email;
    }

    /**
     * Проверяет, помечена ли карточка как удаленная. Удаленная карточка не стирается: по ней остается история
     * завершенных аренд, но выбирать клиента в новые аренды нельзя.
     *
     * @return истина, если карточка помечена как удаленная; для действующего клиента ложь
     */
    public boolean isDeleted() {
        return deleted;
    }

    /**
     * Ставит или снимает пометку удаления. Служба базы клиентов ставит пометку, только если у клиента нет открытых
     * аренд, а снятие пометки возвращает карточку в списки выбора.
     *
     * @param deleted истина, чтобы пометить карточку как удаленную; ложь, чтобы восстановить карточку
     */
    public void setDeleted(boolean deleted) {
        this.deleted = deleted;
    }

    /**
     * Имя для списков и выбора: ФИО и, если карточка удалена, пометка серым.
     *
     * @return фамилия, имя и отчество клиента либо то же самое с пометкой удаленной карточки в конце
     */
    public String getDisplayLabel() {
        return deleted ? fullName + " (удалён)" : fullName;
    }

    @Override
    public String toString() {
        return "Customer{id=" + id + ", fullName='" + fullName + "'" + (deleted ? ", deleted" : "") + "}";
    }

}
