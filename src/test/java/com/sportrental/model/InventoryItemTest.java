package com.sportrental.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.sportrental.testsupport.Fixtures.category;
import static com.sportrental.testsupport.Fixtures.item;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** Проверка единицы инвентаря: начальное состояние и названия состояний и статусов. */
class InventoryItemTest {

    /** Новая единица доступна и имеет хорошее состояние. */
    @Test
    @DisplayName("новая единица доступна и имеет хорошее состояние")
    void defaults() {
        InventoryItem fresh = new InventoryItem();
        assertNull(fresh.getId());
        assertNull(fresh.getInventoryNumber());
        assertNull(fresh.getName());
        assertNull(fresh.getSize());
        assertNull(fresh.getCategory());
        assertEquals(InventoryItem.Condition.GOOD, fresh.getCondition());
        assertEquals(InventoryItem.Status.AVAILABLE, fresh.getStatus());
    }

    /** Поля единицы сохраняются и читаются. */
    @Test
    @DisplayName("поля единицы сохраняются и читаются")
    void fields() {
        Category board = category(2L, "Сноуборды");
        InventoryItem item = item(101L, "BOARD-001", "Сноуборд Burton", category(1L, "Лыжи"));
        assertEquals("170", item.getSize());

        item.setInventoryNumber("BOARD-002");
        item.setName("Сноуборд Jones");
        item.setCategory(board);
        item.setSize("158");
        item.setCondition(InventoryItem.Condition.DAMAGED);
        item.setStatus(InventoryItem.Status.IN_REPAIR);

        assertEquals(101L, item.getId());
        assertEquals("BOARD-002", item.getInventoryNumber());
        assertEquals("Сноуборд Jones", item.getName());
        assertSame(board, item.getCategory());
        assertEquals("158", item.getSize());
        assertEquals(InventoryItem.Condition.DAMAGED, item.getCondition());
        assertEquals(InventoryItem.Status.IN_REPAIR, item.getStatus());
        assertEquals("InventoryItem{id=101, number='BOARD-002', name='Сноуборд Jones'}", item.toString());
    }

    /** Состояния и статусы имеют русские названия. */
    @Test
    @DisplayName("состояния и статусы имеют русские названия")
    void labels() {
        assertEquals("Новое", InventoryItem.Condition.NEW.getLabel());
        assertEquals("Хорошее", InventoryItem.Condition.GOOD.getLabel());
        assertEquals("Изношенное", InventoryItem.Condition.WORN.getLabel());
        assertEquals("Требует ремонта", InventoryItem.Condition.DAMAGED.getLabel());
        assertEquals("Доступна", InventoryItem.Status.AVAILABLE.getLabel());
        assertEquals("В ремонте", InventoryItem.Status.IN_REPAIR.getLabel());
        assertEquals("Списана", InventoryItem.Status.WRITTEN_OFF.getLabel());
        assertEquals(4, InventoryItem.Condition.values().length);
        assertEquals(3, InventoryItem.Status.values().length);
    }

}
