package com.sportrental.testsupport.e2e;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Страница, полученная по HTTP в сквозном тесте: код ответа, адрес перехода
 * при перенаправлении, заголовки ответа и текст разметки, по которому тесты проверяют результат.
 */
public final class Page {

    private static final Pattern SKIP = Pattern.compile("(?is)<(script|style)[^>]*>.*?</\\1>");
    private static final Pattern TAG = Pattern.compile("<[^>]+>");
    private static final Pattern SPACE = Pattern.compile("[\\s\\u00A0]+");
    private static final Pattern CSRF_INPUT = Pattern.compile("<input[^>]*\\bname=\"_csrf\"[^>]*>");
    private static final Pattern VALUE = Pattern.compile("\\bvalue=\"([^\"]*)\"");

    /** Запрошенный адрес с параметрами. */
    public final String path;

    /** Код ответа сервера. */
    public final int status;

    /** Адрес из заголовка Location при перенаправлении, иначе null. */
    public final String location;

    /** Тело ответа как есть. */
    public final String html;

    /** Заголовки ответа сервера: имя заголовка и его значения. */
    private final Map<String, List<String>> headers;

    private String text;

    /**
     * Создает страницу из ответа сервера; видимый текст страницы вычисляется при первом обращении.
     *
     * @param path запрошенный адрес с параметрами
     * @param status код ответа сервера
     * @param location адрес из заголовка Location при перенаправлении; null, если перенаправления нет
     * @param html тело ответа как есть
     * @param headers заголовки ответа сервера: имя заголовка и список его значений
     */
    Page(String path, int status, String location, String html, Map<String, List<String>> headers) {
        this.path = path;
        this.status = status;
        this.location = location;
        this.html = html;
        this.headers = headers;
    }

    /**
     * Первое значение заголовка ответа, например ETag у картинки.
     *
     * @param name имя заголовка без учета регистра
     * @return первое значение заголовка или null, если сервер его не прислал
     */
    public String header(String name) {
        return headers.entrySet().stream()
                .filter(entry -> entry.getKey().equalsIgnoreCase(name))
                .flatMap(entry -> entry.getValue().stream())
                .findFirst()
                .orElse(null);
    }

    /**
     * Видимый текст страницы без тегов и с одинаковыми пробелами.
     *
     * @return текст без скриптов, стилей и тегов, сущности HTML заменены знаками; запоминается после первого вызова
     */
    public String text() {
        if (text == null) {
            String withoutBlocks = SKIP.matcher(html).replaceAll(" ");
            String withoutTags = TAG.matcher(withoutBlocks).replaceAll(" ");
            text = SPACE.matcher(unescape(withoutTags)).replaceAll(" ").trim();
        }
        return text;
    }

    /**
     * Проверяет, что видимый текст страницы содержит фразу (пробелы в фразе не важны).
     *
     * @param phrase фраза, которую ищут в тексте; вид пробелов внутри нее не важен
     * @return истина, если видимый текст страницы содержит фразу
     */
    public boolean contains(String phrase) {
        return text().contains(SPACE.matcher(phrase).replaceAll(" "));
    }

    /**
     * Значение скрытого поля _csrf из любой формы на странице.
     *
     * @return токен для отправки формы; исключение, если на странице нет поля или его значения
     */
    public String csrf() {
        Matcher input = CSRF_INPUT.matcher(html);
        if (!input.find()) {
            throw new IllegalStateException("На странице " + path + " нет скрытого поля _csrf");
        }
        Matcher value = VALUE.matcher(input.group());
        if (!value.find()) {
            throw new IllegalStateException("У поля _csrf на странице " + path + " нет значения");
        }
        return value.group(1);
    }

    /**
     * Первый адрес ссылки (href), содержащей заданный фрагмент; если ссылки нет — null.
     *
     * @param fragment часть адреса ссылки, по которой ссылку ищут
     * @return адрес из href первой подходящей ссылки или null, если ссылки нет
     */
    public String link(String fragment) {
        Matcher href = Pattern.compile("href=\"([^\"]*" + Pattern.quote(fragment) + "[^\"]*)\"").matcher(html);
        return href.find() ? href.group(1) : null;
    }

    /**
     * Значение атрибута value у элемента с заданным именем; если элемента нет — null.
     *
     * @param field имя элемента input, у которого читается значение
     * @return значение атрибута value, пустая строка, если атрибута нет, или null, если элемента нет
     */
    public String value(String field) {
        Matcher input = Pattern.compile("<input[^>]*\\bname=\"" + Pattern.quote(field) + "\"[^>]*>").matcher(html);
        if (!input.find()) {
            return null;
        }
        Matcher value = VALUE.matcher(input.group());
        return value.find() ? value.group(1) : "";
    }

    /**
     * Заменяет сущности HTML знаками, которые они обозначают.
     *
     * @param html текст с сущностями HTML
     * @return тот же текст, где сущности заменены знаками «меньше», «больше», кавычкой, апострофом и амперсандом
     */
    private static String unescape(String html) {
        return html.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&amp;", "&");
    }

}
