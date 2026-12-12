package com.sportrental.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.JpaSort;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Параметры страницы со списком: строка поиска, поле сортировки, направление и номер страницы.
 * Здесь они превращаются в шаблон поиска для запроса и в объект постраничного запроса Spring Data.
 */
public final class ListParams {

    /** Сколько записей выводится на одной странице. */
    public static final int PAGE_SIZE = 10;

    /** Закрытый конструктор: класс содержит только статические методы, экземпляр не создается. */
    private ListParams() {
    }

    /**
     * Шаблон для условия ilike. Пустой поиск дает null, то есть фильтр не нужен. Иначе текст
     * обрамляется символами %, а символы \, % и _ экранируются, чтобы введенный текст искался
     * буквально, а не как подстановка. Регистр текста не меняется: условие ilike само сравнивает
     * без учета регистра, когда это поддерживает локаль базы (UTF-8), а с локалью C ищет
     * точное совпадение — поэтому функцию lower() к кириллице в запросах не применяем.
     *
     * @param text текст поиска, как его ввел пользователь; null или пустая строка означают отсутствие поиска
     * @return шаблон %текст% с экранированными символами подстановки для условия ilike; null, если текст пуст
     */
    public static String pattern(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String escaped = text.trim()
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    /**
     * Постраничный запрос со стандартным числом записей на странице.
     *
     * @param page номер страницы начиная с нуля; отрицательное значение заменяется первой страницей
     * @param sort ключ столбца сортировки из адреса страницы; неизвестный ключ заменяется столбцом по умолчанию
     * @param direction направление сортировки из адреса страницы: desc означает по убыванию, любое другое значение —
     *          по возрастанию
     * @param defaultSort ключ столбца, который используется, если в запросе поле не задано
     * @param allowedSorts разрешенные столбцы: ключ из адреса страницы и путь в запросе JPQL
     * @return постраничный запрос на 10 записей с сортировкой по разрешенному столбцу
     */
    public static Pageable pageable(int page, String sort, String direction, String defaultSort,
                                    Map<String, String> allowedSorts) {
        return pageable(page, PAGE_SIZE, sort, direction, defaultSort, allowedSorts);
    }

    /**
     * Постраничный запрос с заданным числом записей. Поле сортировки берется не из строки запроса
     * напрямую, а из списка разрешенных столбцов, поэтому неизвестное значение не попадает в текст
     * запроса к базе. Неверный номер страницы заменяется первой страницей.
     *
     * @param page номер страницы начиная с нуля; отрицательное значение заменяется первой страницей
     * @param pageSize сколько записей выводить: стандартно 10, а в режиме «Показать ещё» — столько, сколько уже
     *          открыто (10, 20, 30 и так далее)
     * @param sort ключ столбца сортировки из адреса страницы; неизвестный ключ заменяется столбцом по умолчанию
     * @param direction направление сортировки из адреса страницы: desc означает по убыванию, любое другое значение —
     *          по возрастанию
     * @param defaultSort ключ столбца, который используется, если в запросе поле не задано
     * @param allowedSorts разрешенные столбцы: ключ из адреса страницы и путь в запросе JPQL
     * @return постраничный запрос с заданным числом записей и сортировкой по разрешенному столбцу; число записей
     *          меньше 10 заменяется стандартным
     */
    public static Pageable pageable(int page, int pageSize, String sort, String direction, String defaultSort,
                                    Map<String, String> allowedSorts) {
        Sort.Direction way = "desc".equalsIgnoreCase(direction) ? Sort.Direction.DESC : Sort.Direction.ASC;
        return PageRequest.of(Math.max(page, 0), pageSize(pageSize),
                JpaSort.unsafe(way, allowedSorts.get(sortKey(sort, defaultSort, allowedSorts))));
    }

    /**
     * Число записей «Показать ещё»: кратно стандартной странице, не меньше одной и не больше 200 записей.
     *
     * @param size запрошенное число записей: сколько строк списка уже раскрыто читателем
     * @return число записей: 10 при запросе до 10 включительно, иначе округленное вниз до кратного 10, но не более
     *          200
     */
    public static int pageSize(int size) {
        if (size <= PAGE_SIZE) {
            return PAGE_SIZE;
        }
        return Math.min((size / PAGE_SIZE) * PAGE_SIZE, 200);
    }

    /**
     * Ключ столбца, по которому фактически отсортирован список: заданный в адресе или столбец по умолчанию.
     *
     * @param sort ключ столбца из адреса страницы; может быть null
     * @param defaultSort ключ столбца, который берется, когда задан неизвестный ключ или ничего не задано
     * @param allowedSorts разрешенные столбцы: ключ из адреса страницы и путь в запросе JPQL
     * @return ключ sort, если он есть среди разрешенных столбцов, иначе defaultSort
     */
    public static String sortKey(String sort, String defaultSort, Map<String, String> allowedSorts) {
        return sort != null && allowedSorts.containsKey(sort) ? sort : defaultSort;
    }

    /**
     * Направление сортировки в виде asc или desc.
     *
     * @param direction направление из адреса страницы в любом регистре; может быть null
     * @return desc, если параметр равен desc без учета регистра, иначе asc
     */
    public static String direction(String direction) {
        return "desc".equalsIgnoreCase(direction) ? "desc" : "asc";
    }

    /**
     * Параметры фильтров для ссылок сортировки и переходов по страницам: пустые значения пропускаются.
     *
     * @param namesAndValues пары «имя параметра, значение», идущие друг за другом; аргумент без пары игнорируется
     * @return карта «имя параметра — значение» без null и пустых строк, в порядке следования пар; пустая карта, если
     *          заполненных значений нет
     */
    public static Map<String, Object> filters(Object... namesAndValues) {
        Map<String, Object> filters = new LinkedHashMap<>();
        for (int i = 0; i + 1 < namesAndValues.length; i += 2) {
            Object value = namesAndValues[i + 1];
            boolean empty = value == null || (value instanceof String text && text.isBlank());
            if (!empty) {
                filters.put(String.valueOf(namesAndValues[i]), value);
            }
        }
        return filters;
    }

    /**
     * Адрес страницы с параметрами. Значения кодируются, пустые пропускаются, поэтому
     * введенный текст поиска переносится в ссылку без искажений.
     *
     * @param base адрес страницы без параметров или уже с частью параметров
     * @param params параметры и их значения; null и пустые строки пропускаются
     * @return адрес с параметрами: первый присоединяется знаком вопроса, остальные амперсандом, имена и значения
     *          закодированы; если параметров нет, возвращается base без изменений
     */
    public static String url(String base, Map<String, ?> params) {
        StringBuilder link = new StringBuilder(base);
        for (Map.Entry<String, ?> entry : params.entrySet()) {
            Object value = entry.getValue();
            if (value == null || (value instanceof String text && text.isBlank())) {
                continue;
            }
            link.append(link.indexOf("?") < 0 ? "?" : "&")
                    .append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8))
                    .append('=')
                    .append(URLEncoder.encode(String.valueOf(value), StandardCharsets.UTF_8));
        }
        return link.toString();
    }

    /**
     * Ссылки таблицы: сортировка по столбцу и переходы между страницами. В каждой ссылке
     * сохраняются действующие фильтры, поэтому таблица не сбрасывается после щелчка.
     * Адреса собираются здесь, а не в шаблоне: значения параметров кодируются, а имена
     * параметров берутся только из этого класса.
     */
    public static final class TableLinks {

        private final String base;
        private final Map<String, Object> filters;
        private final String sortField;
        private final String direction;

        /**
         * Создает ссылки таблицы для списка по заданному адресу. Фильтры и текущая сортировка запоминаются, чтобы
         * перенести их в каждую ссылку сортировки и перехода по страницам.
         *
         * @param base адрес таблицы, например /inventory
         * @param filters действующие фильтры, их получает метод {@link #filters(Object...)}
         * @param sortField столбец, по которому таблица отсортирована сейчас
         * @param direction направление сортировки: asc или desc
         */
        public TableLinks(String base, Map<String, Object> filters, String sortField, String direction) {
            this.base = base;
            this.filters = filters;
            this.sortField = sortField;
            this.direction = direction;
        }

        /**
         * Столбец, по которому сейчас отсортирована таблица.
         *
         * @return ключ столбца, по которому сейчас отсортирована таблица
         */
        public String getSortField() {
            return sortField;
        }

        /**
         * Направление текущей сортировки: asc или desc.
         *
         * @return направление текущей сортировки: asc или desc
         */
        public String getDirection() {
            return direction;
        }

        /**
         * Ссылка на первую страницу с новой сортировкой. Повторный щелчок по тому же столбцу меняет направление.
         *
         * @param field ключ столбца, по которому щелкнули в заголовке таблицы
         * @return адрес первой страницы с сортировкой по этому столбцу: для текущего столбца направление меняется на
         *          обратное, для другого столбца задается asc
         */
        public String sort(String field) {
            String newDirection = field.equals(sortField) && "asc".equals(direction) ? "desc" : "asc";
            return link(0, field, newDirection);
        }

        /**
         * Ссылка на страницу number с текущей сортировкой.
         *
         * @param number номер страницы начиная с нуля
         * @return адрес страницы с этим номером, текущей сортировкой и фильтрами
         */
        public String page(int number) {
            return link(number, sortField, direction);
        }

        /**
         * Собирает адрес ссылки таблицы: к адресу таблицы добавляются закодированные номер страницы, столбец и
         * направление сортировки, а затем действующие фильтры.
         *
         * @param number номер страницы начиная с нуля
         * @param field ключ столбца, по которому отсортирован список
         * @param way направление сортировки: asc или desc
         * @return адрес таблицы с параметрами страницы, сортировки и фильтрами
         */
        private String link(int number, String field, String way) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("page", number);
            params.put("sort", field);
            params.put("dir", way);
            params.putAll(filters);
            return url(base, params);
        }

    }

    /**
     * Загружает страницу, а если номер вышел за пределы списка (например, после удаления
     * последней записи на последней странице), то последнюю существующую страницу.
     *
     * @param <T> тип записи страницы
     * @param pageable запрошенные параметры страницы: номер, размер и сортировка
     * @param query функция, которая загружает страницу записей из хранилища по параметрам страницы
     * @return страница записей по запрошенному номеру, а если он вышел за пределы списка — последняя существующая
     *          страница; пустой список возвращается как есть
     */
    public static <T> Page<T> fetch(Pageable pageable, Function<Pageable, Page<T>> query) {
        Page<T> result = query.apply(pageable);
        if (result.getTotalPages() > 0 && pageable.getPageNumber() >= result.getTotalPages()) {
            result = query.apply(PageRequest.of(result.getTotalPages() - 1, pageable.getPageSize(), pageable.getSort()));
        }
        return result;
    }

}
