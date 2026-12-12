package com.sportrental.service;

import com.sportrental.model.Category;
import com.sportrental.model.InventoryItem;
import com.sportrental.model.InventoryItem.Condition;
import com.sportrental.model.InventoryItem.Status;
import com.sportrental.model.Tariff;
import com.sportrental.repository.CategoryRepository;
import com.sportrental.repository.InventoryItemRepository;
import com.sportrental.repository.TariffRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.sportrental.testsupport.Checks.notFound;
import static com.sportrental.testsupport.Checks.refused;
import static com.sportrental.testsupport.Fixtures.category;
import static com.sportrental.testsupport.Fixtures.item;
import static com.sportrental.testsupport.Fixtures.tariff;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Проверка каталога инвентаря: единицы с уникальными номерами, категории с тарифами
 * и правила удаления, которые защищают записи, участвующие в арендах.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InventoryServiceTest {

    private static final Pageable FIRST_PAGE = PageRequest.of(0, ListParams.PAGE_SIZE);

    @Mock private InventoryItemRepository inventoryItemRepository;
    @Mock private CategoryRepository categoryRepository;
    @Mock private TariffRepository tariffRepository;

    private InventoryService service;

    private Category ski;
    private Category board;
    private Tariff skiTariff;
    private Tariff boardTariff;
    private InventoryItem ski1;

    /**
     * Создает проверяемую службу каталога с заглушками хранилищ, готовит категории «Лыжи» и «Сноуборды» с тарифами и
     * единицу SKI-001 в категории «Лыжи». Заглушки возвращают сохраняемые объекты без изменений и находят их по
     * номерам; у третьей категории, «Коньки», тарифа нет.
     */
    @BeforeEach
    void setUp() {
        service = new InventoryService(inventoryItemRepository, categoryRepository, tariffRepository);
        ski = category(1L, "Лыжи");
        board = category(2L, "Сноуборды");
        skiTariff = tariff(10L, ski, "200.00", "1000.00");
        boardTariff = tariff(11L, board, "300.00", "1200.00");
        ski1 = item(101L, "SKI-001", "Горные лыжи Salomon", ski);

        when(inventoryItemRepository.save(any(InventoryItem.class))).thenAnswer(call -> call.getArgument(0));
        when(categoryRepository.save(any(Category.class))).thenAnswer(call -> call.getArgument(0));
        when(tariffRepository.save(any(Tariff.class))).thenAnswer(call -> call.getArgument(0));
        when(inventoryItemRepository.findById(101L)).thenReturn(Optional.of(ski1));
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(ski));
        when(categoryRepository.findById(2L)).thenReturn(Optional.of(board));
        when(categoryRepository.findById(3L)).thenReturn(Optional.of(category(3L, "Коньки")));
        when(categoryRepository.findByNameIgnoreCase("Лыжи")).thenReturn(Optional.of(ski));
        when(tariffRepository.findByCategoryId(1L)).thenReturn(Optional.of(skiTariff));
        when(tariffRepository.findByCategoryId(2L)).thenReturn(Optional.of(boardTariff));
        when(tariffRepository.findByCategoryId(3L)).thenReturn(Optional.empty());
    }

    /** Группа тестов «чтение каталога». */
    @Nested
    @DisplayName("чтение каталога")
    class Reading {

        /** Страница каталога строится по фильтрам; выходит за пределы — возвращается последняя. */
        @Test
        @DisplayName("страница каталога строится по фильтрам; выходит за пределы — возвращается последняя")
        void search() {
            PageImpl<InventoryItem> page = new PageImpl<>(List.of(ski1), FIRST_PAGE, 1);
            when(inventoryItemRepository.search("%Salomon%", 1L, Condition.GOOD, Status.AVAILABLE, FIRST_PAGE))
                    .thenReturn(page);
            Pageable beyond = PageRequest.of(4, ListParams.PAGE_SIZE);
            when(inventoryItemRepository.search("%Salomon%", 1L, Condition.GOOD, Status.AVAILABLE, beyond))
                    .thenReturn(new PageImpl<>(List.of(), beyond, 1));

            assertSame(page, service.search(" Salomon ", 1L, Condition.GOOD, Status.AVAILABLE, beyond));
            assertSame(page, service.search(" Salomon ", 1L, Condition.GOOD, Status.AVAILABLE, FIRST_PAGE));
        }

        /** Без поиска и фильтров читается весь каталог. */
        @Test
        @DisplayName("без поиска и фильтров читается весь каталог")
        void searchAll() {
            PageImpl<InventoryItem> page = new PageImpl<>(List.of(ski1), FIRST_PAGE, 7);
            when(inventoryItemRepository.search(null, null, null, null, FIRST_PAGE)).thenReturn(page);
            assertSame(page, service.search("  ", null, null, null, FIRST_PAGE));
        }

        /** Единица находится по номеру или не найдена. */
        @Test
        @DisplayName("единица находится по номеру или не найдена")
        void get() {
            assertSame(ski1, service.get(101L));
            notFound("Единица инвентаря не найдена", () -> service.get(999L));
        }

        /** Для списков выдачи берутся только доступные единицы. */
        @Test
        @DisplayName("для списков выдачи берутся только доступные единицы")
        void availableItems() {
            when(inventoryItemRepository.findByStatusOrderByName(Status.AVAILABLE)).thenReturn(List.of(ski1));
            assertEquals(List.of(ski1), service.availableItems());
        }

        /** Категории читаются по алфавиту. */
        @Test
        @DisplayName("категории читаются по алфавиту")
        void categories() {
            when(categoryRepository.findAllByOrderByNameAsc()).thenReturn(List.of(board, ski));
            assertEquals(List.of(board, ski), service.categories());
        }
    }

    /** Группа тестов «единицы инвентаря». */
    @Nested
    @DisplayName("единицы инвентаря")
    class Items {

        /** Новая единица сохраняется с полями без пробелов по краям. */
        @Test
        @DisplayName("новая единица сохраняется с полями без пробелов по краям")
        void create() {
            InventoryService.Saved saved = service.save(null, "  BIKE-010 ", "  Велосипед городской ", 1L, " 19 ",
                    Condition.WORN, Status.IN_REPAIR);

            assertTrue(saved.changed());
            InventoryItem item = saved.item();
            assertEquals("BIKE-010", item.getInventoryNumber());
            assertEquals("Велосипед городской", item.getName());
            assertEquals("19", item.getSize());
            assertSame(ski, item.getCategory());
            assertEquals(Condition.WORN, item.getCondition());
            assertEquals(Status.IN_REPAIR, item.getStatus());
        }

        /** Новая единица не может взять чужой инвентарный номер. */
        @Test
        @DisplayName("новая единица не может взять чужой инвентарный номер")
        void createWithTakenNumber() {
            when(inventoryItemRepository.findByInventoryNumberIgnoreCase("SKI-001")).thenReturn(Optional.of(ski1));
            refused("Инвентарный номер «SKI-001» уже занят",
                    () -> service.save(null, " SKI-001 ", "Лыжи", 1L, "170", Condition.NEW, Status.AVAILABLE));
            verify(inventoryItemRepository, never()).save(any(InventoryItem.class));
        }

        /** Единица без существующей категории не сохраняется. */
        @Test
        @DisplayName("единица без существующей категории не сохраняется")
        void createUnknownCategory() {
            notFound("Категория не найдена",
                    () -> service.save(null, "BIKE-010", "Велосипед", 99L, "19", Condition.NEW, Status.AVAILABLE));
        }

        /** Единица сохраняется и при своем прежнем номере. */
        @Test
        @DisplayName("единица сохраняется и при своем прежнем номере")
        void keepsOwnNumber() {
            when(inventoryItemRepository.findByInventoryNumberIgnoreCase("SKI-001")).thenReturn(Optional.of(ski1));
            assertTrue(service.save(101L, "SKI-001", "Горные лыжи Salomon Pro", 1L, "175", Condition.GOOD, Status.AVAILABLE)
                    .changed());
        }

        /** Правка без изменений не помечается как изменение и ничего не сохраняет. */
        @Test
        @DisplayName("правка без изменений не помечается как изменение и ничего не сохраняет")
        void unchanged() {
            assertFalse(service.save(101L, " SKI-001 ", "Горные лыжи Salomon", 1L, "170",
                    Condition.GOOD, Status.AVAILABLE).changed());
            verify(inventoryItemRepository, never()).save(any(InventoryItem.class));
        }

        /** Измененные поля записываются в единицу. */
        @Test
        @DisplayName("измененные поля записываются в единицу")
        void changed() {
            assertTrue(service.save(101L, "SKI-001", "Горные лыжи Salomon Pro", 2L, "175",
                    Condition.WORN, Status.IN_REPAIR).changed());
            assertEquals("Горные лыжи Salomon Pro", ski1.getName());
            assertEquals("175", ski1.getSize());
            assertSame(board, ski1.getCategory());
            assertEquals(Condition.WORN, ski1.getCondition());
            assertEquals(Status.IN_REPAIR, ski1.getStatus());
        }

        /** При правке нельзя занять номер другой единицы. */
        @Test
        @DisplayName("при правке нельзя занять номер другой единицы")
        void changedToTakenNumber() {
            InventoryItem ski2 = item(102L, "SKI-002", "Горные лыжи Fischer", ski);
            when(inventoryItemRepository.findByInventoryNumberIgnoreCase("SKI-002")).thenReturn(Optional.of(ski2));
            refused("Инвентарный номер «SKI-002» уже занят",
                    () -> service.save(101L, "SKI-002", "Горные лыжи Salomon", 1L, "170", Condition.GOOD, Status.AVAILABLE));
        }

        /** Правка несуществующей единицы не найдена. */
        @Test
        @DisplayName("правка несуществующей единицы не найдена")
        void unknown() {
            notFound("Единица инвентаря не найдена",
                    () -> service.save(999L, "SKI-009", "Лыжи", 1L, "170", Condition.GOOD, Status.AVAILABLE));
        }

        /** Единица удаляется. */
        @Test
        @DisplayName("единица удаляется")
        void delete() {
            service.delete(101L);
            verify(inventoryItemRepository).delete(ski1);
            verify(inventoryItemRepository).flush();
            notFound("Единица инвентаря не найдена", () -> service.delete(999L));
        }

        /** Единицу, которая указана в арендах, удалить нельзя. */
        @Test
        @DisplayName("единицу, которая указана в арендах, удалить нельзя")
        void deleteUsed() {
            doThrow(new DataIntegrityViolationException("foreign key"))
                    .when(inventoryItemRepository).delete(any(InventoryItem.class));
            refused("Инвентарь «Горные лыжи Salomon» указан в арендах, удалить его нельзя."
                            + " Если он больше не выдается, установите статус «Списана».",
                    () -> service.delete(101L));
        }
    }

    /** Группа тестов «категории и тарифы». */
    @Nested
    @DisplayName("категории и тарифы")
    class Tariffs {

        /** Тарифы читаются вместе с категориями, поиск — по названию категории. */
        @Test
        @DisplayName("тарифы читаются вместе с категориями, поиск — по названию категории")
        void tariffs() {
            List<Tariff> all = List.of(skiTariff, boardTariff);
            when(tariffRepository.searchWithCategory(null)).thenReturn(all);
            when(tariffRepository.searchWithCategory("%Сноу%")).thenReturn(List.of(boardTariff));

            assertEquals(all, service.tariffs("  "));
            assertEquals(List.of(boardTariff), service.tariffs(" Сноу "));
        }

        /** Число единиц по категориям, ключ — номер категории. */
        @Test
        @DisplayName("число единиц по категориям, ключ — номер категории")
        void itemCounts() {
            when(inventoryItemRepository.countByCategory())
                    .thenReturn(List.<Object[]>of(new Object[]{1L, 5L}, new Object[]{2L, 3L}));
            assertEquals(Map.of(1L, 5L, 2L, 3L), service.itemCounts());

            when(inventoryItemRepository.countByCategory()).thenReturn(List.of());
            assertTrue(service.itemCounts().isEmpty());
        }

        /** Тариф категории находится по ее номеру или не найден. */
        @Test
        @DisplayName("тариф категории находится по ее номеру или не найден")
        void getTariff() {
            assertSame(skiTariff, service.getTariff(1L));
            notFound("Тариф не найден", () -> service.getTariff(99L));
        }

        /** Цены должны быть заданы и больше нуля. */
        @Test
        @DisplayName("цены должны быть заданы и больше нуля")
        void pricesRequired() {
            BigDecimal zero = BigDecimal.ZERO;
            refused("Цены за час и за сутки должны быть больше нуля",
                    () -> service.saveCategory(null, "Самокаты", null, new BigDecimal("500.00")));
            refused("Цены за час и за сутки должны быть больше нуля",
                    () -> service.saveCategory(null, "Самокаты", zero, new BigDecimal("500.00")));
            refused("Цены за час и за сутки должны быть больше нуля",
                    () -> service.saveCategory(null, "Самокаты", new BigDecimal("-1"), new BigDecimal("500.00")));
            refused("Цены за час и за сутки должны быть больше нуля",
                    () -> service.saveCategory(null, "Самокаты", new BigDecimal("150.00"), null));
            refused("Цены за час и за сутки должны быть больше нуля",
                    () -> service.saveCategory(null, "Самокаты", new BigDecimal("150.00"), zero));
            verify(tariffRepository, never()).save(any(Tariff.class));
        }

        /** Категория с уже существующим названием не создается и не переименовывается. */
        @Test
        @DisplayName("категория с уже существующим названием не создается и не переименовывается")
        void duplicateName() {
            refused("Категория «Лыжи» уже существует",
                    () -> service.saveCategory(null, "  Лыжи ", new BigDecimal("250.00"), new BigDecimal("900.00")));
            refused("Категория «Лыжи» уже существует",
                    () -> service.saveCategory(2L, "Лыжи", new BigDecimal("250.00"), new BigDecimal("900.00")));
            verify(tariffRepository, never()).save(any(Tariff.class));
        }

        /** Новая категория создается вместе с тарифом. */
        @Test
        @DisplayName("новая категория создается вместе с тарифом")
        void createCategory() {
            when(categoryRepository.findByNameIgnoreCase("Самокаты")).thenReturn(Optional.empty());
            assertTrue(service.saveCategory(null, "  Самокаты  ", new BigDecimal("150.00"), new BigDecimal("500.00")));

            ArgumentCaptor<Category> categoryCaptor = ArgumentCaptor.forClass(Category.class);
            verify(categoryRepository).save(categoryCaptor.capture());
            assertEquals("Самокаты", categoryCaptor.getValue().getName());

            ArgumentCaptor<Tariff> tariffCaptor = ArgumentCaptor.forClass(Tariff.class);
            verify(tariffRepository).save(tariffCaptor.capture());
            assertSame(categoryCaptor.getValue(), tariffCaptor.getValue().getCategory());
            assertEquals(new BigDecimal("150.00"), tariffCaptor.getValue().getPricePerHour());
            assertEquals(new BigDecimal("500.00"), tariffCaptor.getValue().getPricePerDay());
        }

        /** Переименование категории и новые цены сохраняются. */
        @Test
        @DisplayName("переименование категории и новые цены сохраняются")
        void renamedCategory() {
            assertTrue(service.saveCategory(2L, "Сноуборды горные", new BigDecimal("310.00"), new BigDecimal("1200.00")));
            assertEquals("Сноуборды горные", board.getName());
            assertSame(board, boardTariff.getCategory());
            assertEquals(new BigDecimal("310.00"), boardTariff.getPricePerHour());
            assertEquals(new BigDecimal("1200.00"), boardTariff.getPricePerDay());
        }

        /** Те же цены с другим числом знаков после запятой изменением не считаются. */
        @Test
        @DisplayName("те же цены с другим числом знаков после запятой изменением не считаются")
        void samePrices() {
            assertFalse(service.saveCategory(2L, "Сноуборды", new BigDecimal("300.0"), new BigDecimal("1200.000")));
            verify(categoryRepository, never()).save(any(Category.class));
            verify(tariffRepository, never()).save(any(Tariff.class));
        }

        /** У существующей категории без тарифа цены заполняются. */
        @Test
        @DisplayName("у существующей категории без тарифа цены заполняются")
        void missingTariff() {
            assertTrue(service.saveCategory(3L, "Коньки", new BigDecimal("200.00"), new BigDecimal("700.00")));
            ArgumentCaptor<Tariff> tariffCaptor = ArgumentCaptor.forClass(Tariff.class);
            verify(tariffRepository).save(tariffCaptor.capture());
            assertEquals(3L, tariffCaptor.getValue().getCategory().getId());
            assertEquals(new BigDecimal("200.00"), tariffCaptor.getValue().getPricePerHour());
        }

        /** Правка несуществующей категории не найдена. */
        @Test
        @DisplayName("правка несуществующей категории не найдена")
        void unknownCategory() {
            notFound("Категория не найдена",
                    () -> service.saveCategory(99L, "Лыжи новые", new BigDecimal("200.00"), new BigDecimal("1000.00")));
        }

        /** Категория удаляется вместе с тарифом. */
        @Test
        @DisplayName("категория удаляется вместе с тарифом")
        void deleteCategory() {
            service.deleteCategory(1L);
            verify(tariffRepository).delete(skiTariff);
            verify(categoryRepository).delete(ski);
            verify(categoryRepository).flush();
        }

        /** Категория без тарифа удаляется без обращения к тарифам. */
        @Test
        @DisplayName("категория без тарифа удаляется без обращения к тарифам")
        void deleteCategoryWithoutTariff() {
            service.deleteCategory(3L);
            verify(tariffRepository, never()).delete(any(Tariff.class));
            verify(categoryRepository).delete(any(Category.class));
            notFound("Категория не найдена", () -> service.deleteCategory(99L));
        }

        /** Категория, в которой есть инвентарь, не удаляется. */
        @Test
        @DisplayName("категория, в которой есть инвентарь, не удаляется")
        void deleteUsedCategory() {
            doThrow(new DataIntegrityViolationException("foreign key"))
                    .when(categoryRepository).delete(any(Category.class));
            refused("В категории «Лыжи» есть инвентарь, удалить ее нельзя.", () -> service.deleteCategory(1L));
        }
    }

}
