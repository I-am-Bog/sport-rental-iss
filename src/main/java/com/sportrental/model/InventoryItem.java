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

/**
 * Единица инвентаря с инвентарным номером, размером, состоянием и статусом.
 * Относится к категории и участвует в арендах.
 */
@Entity
@Table(name = "inventory_items")
public class InventoryItem {

    /** Физическое состояние единицы, его отмечает сотрудник при осмотре. */
    public enum Condition {
        /** Новое: единица поступила в пункт новой и признаков использования не имеет. */
        NEW("Новое"),
        /** Хорошее: исправная, без заметного износа. */
        GOOD("Хорошее"),
        /** Изношенное: еще исправная, но с заметным износом. */
        WORN("Изношенное"),
        /**
         * Требует ремонта: поврежденная. При приеме в этом состоянии единице назначается статус «в ремонте» или
         * «списана».
         */
        DAMAGED("Требует ремонта");

        private final String label;

        /**
         * Создает состояние с русским названием.
         *
         * @param label русское название состояния, например «Новое»
         */
        Condition(String label) {
            this.label = label;
        }

        /**
         * Возвращает русское название состояния, им подписываются пункты выбора состояния в формах и сообщениях об
         * ошибке.
         *
         * @return название состояния на русском языке: «Новое», «Хорошее», «Изношенное» или «Требует ремонта»
         */
        public String getLabel() {
            return label;
        }
    }

    /** Статус единицы. Занятость на срок определяется арендами, а не этим полем. */
    public enum Status {
        /** Доступна: единица выдается, если на нужный срок она не занята арендами. */
        AVAILABLE("Доступна"),
        /** В ремонте: единица не выдается, пока сотрудник не вернет ей статус «доступна». */
        IN_REPAIR("В ремонте"),
        /** Списана: единица больше не выдается. Так помечают инвентарь, который нельзя удалить из-за аренд. */
        WRITTEN_OFF("Списана");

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

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "inventory_number", nullable = false, unique = true, length = 30)
    private String inventoryNumber;

    @Column(nullable = false, length = 150)
    private String name;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    @Column(nullable = false, length = 20)
    private String size;

    @Column(name = "condition", nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private Condition condition = Condition.GOOD;

    @Column(nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private Status status = Status.AVAILABLE;

    /**
     * Создает пустую единицу инвентаря. Новая единица сразу получает состояние «хорошее» и статус «доступна», а
     * номер, название, категорию и размер задает служба каталога.
     */
    public InventoryItem() {
    }

    /**
     * Возвращает идентификатор единицы инвентаря, под которым она хранится в базе.
     *
     * @return идентификатор единицы инвентаря или null, если единица еще не сохранена
     */
    public Long getId() {
        return id;
    }

    /**
     * Возвращает инвентарный номер единицы, например SKI-001. Номер уникален: второй единицы с тем же номером, даже в
     * другом регистре букв, быть не может.
     *
     * @return инвентарный номер, до 30 символов; null у единицы без номера
     */
    public String getInventoryNumber() {
        return inventoryNumber;
    }

    /**
     * Задает инвентарный номер единицы. Уникальность номера проверяет служба каталога: номер, занятый другой
     * единицей, не сохраняется.
     *
     * @param inventoryNumber новый инвентарный номер, до 30 символов, без пробелов по краям
     */
    public void setInventoryNumber(String inventoryNumber) {
        this.inventoryNumber = inventoryNumber;
    }

    /**
     * Возвращает название единицы, например «Горные лыжи Salomon». По названию ищут в каталоге, оно же показывается в
     * списках аренд.
     *
     * @return название единицы, до 150 символов; null, если название не задано
     */
    public String getName() {
        return name;
    }

    /**
     * Задает название единицы инвентаря.
     *
     * @param name новое название, до 150 символов, без пробелов по краям
     */
    public void setName(String name) {
        this.name = name;
    }

    /**
     * Возвращает категорию, к которой относится единица, например «Лыжи». Через категорию находится тариф, по
     * которому считается стоимость аренды.
     *
     * @return категория единицы инвентаря; null, если категория еще не задана
     */
    public Category getCategory() {
        return category;
    }

    /**
     * Задает категорию, к которой относится единица. Смена категории меняет и тариф, по которому считается стоимость
     * аренды.
     *
     * @param category категория единицы инвентаря; null не допускается, поле обязательное
     */
    public void setCategory(Category category) {
        this.category = category;
    }

    /**
     * Возвращает размер единицы строкой, например 170 для лыж или 42 для коньков. По размеру идет поиск в каталоге.
     *
     * @return размер единицы строкой, до 20 символов; null, если размер не задан
     */
    public String getSize() {
        return size;
    }

    /**
     * Задает размер единицы инвентаря.
     *
     * @param size новый размер строкой, до 20 символов, без пробелов по краям
     */
    public void setSize(String size) {
        this.size = size;
    }

    /**
     * Возвращает физическое состояние единицы. Его отмечает сотрудник при приеме инвентаря; у новой единицы состояние
     * «хорошее».
     *
     * @return физическое состояние единицы инвентаря; у новой единицы «хорошее»
     */
    public Condition getCondition() {
        return condition;
    }

    /**
     * Задает физическое состояние единицы. При приеме инвентаря состояние «требует ремонта» сочетается со статусом «в
     * ремонте» или «списана».
     *
     * @param condition новое физическое состояние единицы инвентаря
     */
    public void setCondition(Condition condition) {
        this.condition = condition;
    }

    /**
     * Возвращает статус единицы: «доступна», «в ремонте» или «списана». Статус показывает, выдается ли единица
     * вообще, а занятость на срок определяется ее арендами.
     *
     * @return статус единицы инвентаря; у новой единицы «доступна»
     */
    public Status getStatus() {
        return status;
    }

    /**
     * Задает статус единицы. Статус «списана» ставится вместо удаления: единицу, которая указана в арендах, база
     * удалить не позволяет.
     *
     * @param status новый статус единицы инвентаря
     */
    public void setStatus(Status status) {
        this.status = status;
    }

    @Override
    public String toString() {
        return "InventoryItem{id=" + id + ", number='" + inventoryNumber + "', name='" + name + "'}";
    }

}
