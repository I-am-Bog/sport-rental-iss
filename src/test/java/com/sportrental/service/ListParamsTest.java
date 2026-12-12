package com.sportrental.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Проверка вспомогательного класса списков: поиск, сортировка, страницы и ссылки таблицы. */
class ListParamsTest {

    private static final Map<String, String> SORTS = Map.of("name", "i.name", "start", "r.startTime");

    /** Пустой поиск не создает фильтр. */
    @Test
    @DisplayName("пустой поиск не создает фильтр")
    void patternEmpty() {
        assertNull(ListParams.pattern(null));
        assertNull(ListParams.pattern(""));
        assertNull(ListParams.pattern("   "));
    }

    /** Текст поиска обрамляется символами % и обрезается по краям. */
    @Test
    @DisplayName("текст поиска обрамляется символами % и обрезается по краям")
    void patternWraps() {
        assertEquals("%лыжи%", ListParams.pattern("  лыжи "));
        assertEquals("%Sam-002%", ListParams.pattern("Sam-002"));
    }

    /** Символы подстановки в тексте поиска экранируются. */
    @Test
    @DisplayName("символы подстановки в тексте поиска экранируются")
    void patternEscapesWildcards() {
        assertEquals("%a\\%b%", ListParams.pattern("a%b"));
        assertEquals("%a\\_b%", ListParams.pattern("a_b"));
        assertEquals("%a\\\\b%", ListParams.pattern("a\\b"));
        assertEquals("%100\\\\\\%\\_x%", ListParams.pattern("100\\%_x"));
    }

    /** Страница по умолчанию: 10 записей, неизвестная сортировка заменяется стандартной. */
    @Test
    @DisplayName("страница по умолчанию: 10 записей, неизвестная сортировка заменяется стандартной")
    void pageableDefaults() {
        Pageable pageable = ListParams.pageable(0, "unknown", "asc", "name", SORTS);
        assertEquals(10, pageable.getPageSize());
        assertEquals(0, pageable.getPageNumber());
        assertEquals(Sort.Direction.ASC, pageable.getSort().getOrderFor("i.name").getDirection());
    }

    /** Отрицательный номер страницы заменяется первой страницей. */
    @Test
    @DisplayName("отрицательный номер страницы заменяется первой страницей")
    void pageableNegativePage() {
        Pageable pageable = ListParams.pageable(-3, null, null, "start", SORTS);
        assertEquals(0, pageable.getPageNumber());
        assertEquals(Sort.Direction.ASC, pageable.getSort().getOrderFor("r.startTime").getDirection());
    }

    /** Направление desc учитывается в любом регистре, остальное считается asc. */
    @Test
    @DisplayName("направление desc учитывается в любом регистре, остальное считается asc")
    void pageableDirection() {
        Pageable desc = ListParams.pageable(2, "start", "DESC", "name", SORTS);
        assertEquals(Sort.Direction.DESC, desc.getSort().getOrderFor("r.startTime").getDirection());
        assertEquals(2, desc.getPageNumber());

        Pageable asc = ListParams.pageable(2, "start", "down", "name", SORTS);
        assertEquals(Sort.Direction.ASC, asc.getSort().getOrderFor("r.startTime").getDirection());
    }

    /** Размер страницы берется из режима «Показать ещё». */
    @Test
    @DisplayName("размер страницы берется из режима «Показать ещё»")
    void pageableWithSize() {
        Pageable pageable = ListParams.pageable(0, 35, "name", null, "start", SORTS);
        assertEquals(30, pageable.getPageSize());
    }

    /** Число записей «Показать ещё»: кратно 10, не меньше 10 и не больше 200. */
    @Test
    @DisplayName("число записей «Показать ещё»: кратно 10, не меньше 10 и не больше 200")
    void pageSize() {
        assertEquals(10, ListParams.pageSize(-5));
        assertEquals(10, ListParams.pageSize(0));
        assertEquals(10, ListParams.pageSize(10));
        assertEquals(10, ListParams.pageSize(11));
        assertEquals(10, ListParams.pageSize(19));
        assertEquals(20, ListParams.pageSize(20));
        assertEquals(20, ListParams.pageSize(29));
        assertEquals(120, ListParams.pageSize(123));
        assertEquals(190, ListParams.pageSize(199));
        assertEquals(200, ListParams.pageSize(200));
        assertEquals(200, ListParams.pageSize(201));
        assertEquals(200, ListParams.pageSize(250));
    }

    /** Ключ сортировки берется только из списка разрешенных столбцов. */
    @Test
    @DisplayName("ключ сортировки берется только из списка разрешенных столбцов")
    void sortKey() {
        assertEquals("start", ListParams.sortKey("start", "name", SORTS));
        assertEquals("name", ListParams.sortKey("id; drop table rentals", "name", SORTS));
        assertEquals("name", ListParams.sortKey(null, "name", SORTS));
    }

    /** Направление сортировки приводится к asc или desc. */
    @Test
    @DisplayName("направление сортировки приводится к asc или desc")
    void direction() {
        assertEquals("desc", ListParams.direction("desc"));
        assertEquals("desc", ListParams.direction("Desc"));
        assertEquals("asc", ListParams.direction("asc"));
        assertEquals("asc", ListParams.direction(null));
        assertEquals("asc", ListParams.direction("sideways"));
    }

    /** В фильтры попадают только заполненные значения, порядок сохраняется. */
    @Test
    @DisplayName("в фильтры попадают только заполненные значения, порядок сохраняется")
    void filtersSkipEmpty() {
        Map<String, Object> filters = ListParams.filters(
                "search", "  ", "status", "ACTIVE", "category", null, "page", 0, "size", "");
        assertEquals(Map.of("status", "ACTIVE", "page", 0), filters);
        assertEquals(List.of("status", "page"), new ArrayList<>(filters.keySet()));
    }

    /** Непарный последний аргумент фильтров игнорируется. */
    @Test
    @DisplayName("непарный последний аргумент фильтров игнорируется")
    void filtersOddArguments() {
        Map<String, Object> filters = ListParams.filters("search", "лыжи", "status");
        assertEquals(Map.of("search", "лыжи"), filters);
    }

    /** Адрес без параметров не меняется. */
    @Test
    @DisplayName("адрес без параметров не меняется")
    void urlWithoutParams() {
        assertEquals("/rentals", ListParams.url("/rentals", Map.of()));
    }

    /** Значения параметров кодируются, пустые пропускаются. */
    @Test
    @DisplayName("значения параметров кодируются, пустые пропускаются")
    void urlEncodesValues() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("search", "горный велосипед");
        params.put("status", "  ");
        params.put("page", 2);
        assertEquals("/rentals?search=%D0%B3%D0%BE%D1%80%D0%BD%D1%8B%D0%B9+%D0%B2%D0%B5%D0%BB%D0%BE%D1%81%D0%B8%D0%BF%D0%B5%D0%B4&page=2",
                ListParams.url("/rentals", params));
    }

    /** В адресе, где уже есть вопросик, параметры добавляются через &amp;. */
    @Test
    @DisplayName("в адресе, где уже есть вопросик, параметры добавляются через &")
    void urlAfterQuestionMark() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("edit", 7);
        params.put("page", 1);
        assertEquals("/tariffs?edit=7&page=1", ListParams.url("/tariffs", params));
        assertEquals("/tariffs?x=1&edit=7&page=1", ListParams.url("/tariffs?x=1", params));
    }

    /** Ссылки таблицы хранят текущую сортировку и направление. */
    @Test
    @DisplayName("ссылки таблицы хранят текущую сортировку и направление")
    void tableLinksCurrentState() {
        ListParams.TableLinks links = new ListParams.TableLinks(
                "/rentals", ListParams.filters("search", "лыжи"), "start", "desc");
        assertEquals("start", links.getSortField());
        assertEquals("desc", links.getDirection());
    }

    /** Повторный щелчок по тому же столбцу меняет направление и возвращает на первую страницу. */
    @Test
    @DisplayName("повторный щелчок по тому же столбцу меняет направление и возвращает на первую страницу")
    void tableLinksSort() {
        ListParams.TableLinks ascending = new ListParams.TableLinks(
                "/rentals", ListParams.filters("search", "лыжи"), "start", "asc");
        assertEquals("/rentals?page=0&sort=start&dir=desc&search=%D0%BB%D1%8B%D0%B6%D0%B8",
                ascending.sort("start"));
        assertEquals("/rentals?page=0&sort=customer&dir=asc&search=%D0%BB%D1%8B%D0%B6%D0%B8",
                ascending.sort("customer"));

        ListParams.TableLinks descending = new ListParams.TableLinks(
                "/rentals", ListParams.filters(), "start", "desc");
        assertEquals("/rentals?page=0&sort=start&dir=asc", descending.sort("start"));
    }

    /** Переход на страницу сохраняет сортировку и фильтры. */
    @Test
    @DisplayName("переход на страницу сохраняет сортировку и фильтры")
    void tableLinksPage() {
        ListParams.TableLinks links = new ListParams.TableLinks(
                "/inventory", ListParams.filters("category", 3, "status", "IN_REPAIR"), "name", "asc");
        assertEquals("/inventory?page=3&sort=name&dir=asc&category=3&status=IN_REPAIR", links.page(3));
        assertEquals("/inventory?page=0&sort=name&dir=asc&category=3&status=IN_REPAIR", links.page(0));
    }

    /** Сортировка по столбцу переносит в ссылку числовые и текстовые фильтры. */
    @Test
    @DisplayName("сортировка по столбцу переносит в ссылку числовые и текстовые фильтры")
    void tableLinksSortKeepsFilters() {
        ListParams.TableLinks links = new ListParams.TableLinks(
                "/inventory", ListParams.filters("category", 3, "condition", "NEW"), "name", "asc");
        assertEquals("/inventory?page=0&sort=name&dir=desc&category=3&condition=NEW", links.sort("name"));
        assertEquals("/inventory?page=0&sort=size&dir=asc&category=3&condition=NEW", links.sort("size"));
    }

    /** Страница внутри списка не запрашивается повторно. */
    @Test
    @DisplayName("страница внутри списка не запрашивается повторно")
    void fetchKeepsPage() {
        Pageable requested = PageRequest.of(1, 10);
        PageImpl<String> page = new PageImpl<>(List.of("a"), requested, 25);
        assertSame(page, ListParams.fetch(requested, pageable -> page));
    }

    /** Номер страницы за пределами списка заменяется последней существующей страницей. */
    @Test
    @DisplayName("номер страницы за пределами списка заменяется последней существующей страницей")
    void fetchReturnsLastPage() {
        Pageable requested = PageRequest.of(7, 10, Sort.by("name"));
        List<Pageable> asked = new ArrayList<>();
        // база вернула 25 записей: страница 7 пустая, страниц всего 3
        Page<String> page = ListParams.fetch(requested, pageable -> {
            asked.add(pageable);
            return new PageImpl<String>(pageable.getPageNumber() < 3 ? List.of("a") : List.of(), pageable, 25);
        });
        assertEquals(2, asked.size());
        assertEquals(2, page.getNumber());
        assertEquals(2, asked.get(1).getPageNumber());
        assertEquals(10, asked.get(1).getPageSize());
        assertEquals(Sort.by("name"), asked.get(1).getSort());
    }

    /** Единственная существующая страница не вызывает лишнего запроса. */
    @Test
    @DisplayName("единственная существующая страница не вызывает лишнего запроса")
    void fetchLastExistingPage() {
        Pageable requested = PageRequest.of(2, 10);
        List<Pageable> asked = new ArrayList<>();
        Page<String> page = ListParams.fetch(requested, pageable -> {
            asked.add(pageable);
            return new PageImpl<String>(List.of("a"), pageable, 25);
        });
        assertEquals(1, asked.size());
        assertEquals(2, page.getNumber());
    }

    /** Пустой список возвращается как есть. */
    @Test
    @DisplayName("пустой список возвращается как есть")
    void fetchEmptyList() {
        Pageable requested = PageRequest.of(4, 10);
        List<Pageable> asked = new ArrayList<>();
        PageImpl<String> empty = new PageImpl<>(List.of(), requested, 0);
        Page<String> page = ListParams.fetch(requested, pageable -> {
            asked.add(pageable);
            return empty;
        });
        assertEquals(1, asked.size());
        assertTrue(page.isEmpty());
    }

}
