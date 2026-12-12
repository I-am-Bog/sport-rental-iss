package com.sportrental.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Аренда: факт выдачи единицы инвентаря клиенту на срок.
 * Связывает клиента, единицу инвентаря и сотрудника, который оформил выдачу.
 * Стоимость сохраняется в самой аренде, чтобы смена тарифа не переписывала историю.
 */
@Entity
@Table(name = "rentals")
public class Rental {

    /** Статус аренды. */
    public enum Status {
        /** Забронирована клиентом, ждет выдачи. */
        BOOKED("Забронирована"),
        /** Выдана клиенту, инвентарь находится у него. */
        ACTIVE("Выдана"),
        /** Инвентарь возвращен, аренда закрыта. */
        RETURNED("Возвращена"),
        /** Бронь не была использована до конца срока и закрыта ежедневной задачей. */
        EXPIRED("Истекла");

        private final String label;

        /**
         * Создает статус с русским названием.
         *
         * @param label русское название статуса, под которым он выводится на страницах
         */
        Status(String label) {
            this.label = label;
        }

        /**
         * Возвращает русское название статуса, под которым статус выводится на страницах.
         *
         * @return название статуса на русском языке
         */
        public String getLabel() {
            return label;
        }
    }

    /**
     * Создает пустую аренду со статусом «забронирована» и нулевой стоимостью. Клиента, единицу инвентаря и срок
     * задает служба аренд перед сохранением.
     */
    public Rental() {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "item_id", nullable = false)
    private InventoryItem item;

    /** Сотрудник, оформивший выдачу. Заполнен после выдачи, у брони равен null. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "staff_user_id")
    private User staffUser;

    @Column(name = "start_time", nullable = false)
    private LocalDateTime startTime;

    @Column(name = "planned_end", nullable = false)
    private LocalDateTime plannedEnd;

    @Column(name = "actual_end")
    private LocalDateTime actualEnd;

    @Column(nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private Status status = Status.BOOKED;

    @Column(name = "total_cost", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalCost = BigDecimal.ZERO;

    /**
     * Возвращает идентификатор аренды.
     *
     * @return идентификатор аренды или null, если аренда еще не сохранена
     */
    public Long getId() {
        return id;
    }

    /**
     * Возвращает клиента, которому забронирована или выдана единица инвентаря. Клиентом может быть и удаленная
     * карточка: завершенные аренды остаются в истории.
     *
     * @return клиент аренды; null, если клиент еще не задан
     */
    public Customer getCustomer() {
        return customer;
    }

    /**
     * Задает клиента, на которого оформляется аренда.
     *
     * @param customer клиент аренды; null не допускается, поле обязательное
     */
    public void setCustomer(Customer customer) {
        this.customer = customer;
    }

    /**
     * Возвращает единицу инвентаря, забронированную или выданную этой арендой. База не позволяет удалить единицу,
     * пока на нее ссылается хотя бы одна аренда.
     *
     * @return единица инвентаря аренды; null, если единица еще не задана
     */
    public InventoryItem getItem() {
        return item;
    }

    /**
     * Задает единицу инвентаря аренды. При изменении брони единицу можно заменить на другую.
     *
     * @param item единица инвентаря; null не допускается, поле обязательное
     */
    public void setItem(InventoryItem item) {
        this.item = item;
    }

    /**
     * Возвращает учетную запись сотрудника, который оформил выдачу инвентаря. У брони поле пусто: оно заполняется при
     * выдаче.
     *
     * @return сотрудник, оформивший выдачу, или null, если инвентарь еще не выдан
     */
    public User getStaffUser() {
        return staffUser;
    }

    /**
     * Задает сотрудника, который оформил выдачу инвентаря.
     *
     * @param staffUser учетная запись сотрудника или null, если инвентарь еще не выдан
     */
    public void setStaffUser(User staffUser) {
        this.staffUser = staffUser;
    }

    /**
     * Возвращает время начала аренды. У брони это начало забронированного интервала, а при выдаче поле
     * перезаписывается фактическим временем выдачи.
     *
     * @return время начала аренды; null у аренды без срока
     */
    public LocalDateTime getStartTime() {
        return startTime;
    }

    /**
     * Задает время начала аренды.
     *
     * @param startTime время начала аренды
     */
    public void setStartTime(LocalDateTime startTime) {
        this.startTime = startTime;
    }

    /**
     * Возвращает плановое время возврата инвентаря. Бронь, которую не выдали к этому времени, закрывается со статусом
     * «истекла».
     *
     * @return плановое время возврата; null у аренды без срока
     */
    public LocalDateTime getPlannedEnd() {
        return plannedEnd;
    }

    /**
     * Задает плановое время возврата инвентаря. Окончание всегда позже начала, иначе аренду нельзя сохранить.
     *
     * @param plannedEnd плановое время возврата, позже времени начала аренды
     */
    public void setPlannedEnd(LocalDateTime plannedEnd) {
        this.plannedEnd = plannedEnd;
    }

    /**
     * Возвращает фактическое время возврата инвентаря. Поле заполняется при приеме инвентаря: у возвращенной аренды
     * оно заполнено всегда, у остальных пусто, этого требует база.
     *
     * @return фактическое время возврата или null, если инвентарь еще не возвращен
     */
    public LocalDateTime getActualEnd() {
        return actualEnd;
    }

    /**
     * Задает фактическое время возврата. Служба аренд заполняет поле при приеме инвентаря вместе со статусом
     * «возвращена».
     *
     * @param actualEnd фактическое время возврата, не раньше времени начала аренды
     */
    public void setActualEnd(LocalDateTime actualEnd) {
        this.actualEnd = actualEnd;
    }

    /**
     * Возвращает статус аренды. Новая запись создается со статусом «забронирована», а при выдаче в момент оформления
     * сразу «выдана».
     *
     * @return статус аренды; у новой аренды «забронирована»
     */
    public Status getStatus() {
        return status;
    }

    /**
     * Задает статус аренды. Статус «возвращена» требует заполненного фактического времени возврата, поэтому оба поля
     * меняются вместе.
     *
     * @param status новый статус аренды
     */
    public void setStatus(Status status) {
        this.status = status;
    }

    /**
     * Возвращает стоимость аренды за время от начала до планового окончания с двумя знаками после запятой. Стоимость
     * хранится в самой аренде, поэтому смена тарифа не меняет историю; штрафы в нее не входят, они проходят
     * отдельными платежами.
     *
     * @return стоимость аренды, неотрицательная; нуль у новой аренды
     */
    public BigDecimal getTotalCost() {
        return totalCost;
    }

    /**
     * Задает стоимость аренды. Служба аренд пересчитывает ее по тарифу при оформлении, изменении брони и выдаче.
     *
     * @param totalCost стоимость аренды, неотрицательная, с двумя знаками после запятой
     */
    public void setTotalCost(BigDecimal totalCost) {
        this.totalCost = totalCost;
    }

    /**
     * Аренда держит единицу инвентаря: бронь на будущее или выданный инвентарь. Истекшая бронь единицу освобождает.
     *
     * @return истина, если аренда имеет статус «забронирована» или «выдана»; для возвращенной и истекшей ложь
     */
    public boolean isOpen() {
        return status == Status.BOOKED || status == Status.ACTIVE;
    }

    /**
     * Бронь, срок которой еще можно изменить, или истекшая бронь, которую можно перенести на новое время.
     *
     * @return истина, если аренда имеет статус «забронирована» или «истекла»; для выданной и возвращенной ложь
     */
    public boolean isEditable() {
        return status == Status.BOOKED || status == Status.EXPIRED;
    }

    /**
     * Просроченный возврат: инвентарь выдан, а плановый срок уже прошел.
     *
     * @param moment момент времени, на который проверяется просрочка
     * @return истина, если инвентарь выдан и момент совпадает с плановым сроком или позже него; иначе ложь
     */
    public boolean isOverdue(LocalDateTime moment) {
        return status == Status.ACTIVE && !moment.isBefore(plannedEnd);
    }

    /**
     * Находится ли инвентарь у клиента в указанный момент времени. Выданный инвентарь считается у клиента и после
     * планового срока, пока его не примут.
     *
     * @param moment момент времени, на который проверяется занятость
     * @return истина, если в этот момент выданная аренда уже началась, а бронь началась и еще не кончилась; иначе
     *          ложь
     */
    public boolean isRunningAt(LocalDateTime moment) {
        if (status == Status.ACTIVE) {
            return !moment.isBefore(startTime);
        }
        return status == Status.BOOKED && !moment.isBefore(startTime) && moment.isBefore(plannedEnd);
    }
}
