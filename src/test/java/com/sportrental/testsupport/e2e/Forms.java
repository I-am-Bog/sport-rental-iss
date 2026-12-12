package com.sportrental.testsupport.e2e;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Помощники сквозных тестов, которые работают с формами: собирают поля формы в карту,
 * кодируют значение для адреса страницы, проверяют фразу на странице и читают сообщения
 * об успехе и об отказе после перехода между страницами.
 */
public final class Forms {

    /** Блок сообщения об успешном действии из fragments/messages. */
    private static final Pattern SUCCESS =
            Pattern.compile("(?s)<div class=\"alert alert-success\" role=\"status\">\\s*<span[^>]*>(.*?)</span>");
    /** Блок сообщения об отказе из fragments/messages. */
    private static final Pattern ERROR =
            Pattern.compile("(?s)<div class=\"alert alert-danger\" role=\"alert\">\\s*<span[^>]*>(.*?)</span>");
    /** Последовательность пробельных знаков, которая в тексте сообщения заменяется одним пробелом. */
    private static final Pattern SPACE = Pattern.compile("\\s+");

    /** Закрытый конструктор: класс содержит только статические методы, экземпляры не создаются. */
    private Forms() {
    }

    /**
     * Собирает поля формы из пар «имя, значение», которые идут аргументами по порядку.
     *
     * @param pairs имена и значения полей формы, чередуясь: имя, значение, имя, значение
     * @return карта полей формы в порядке аргументов
     */
    public static Map<String, String> form(Object... pairs) {
        Map<String, String> form = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            form.put((String) pairs[i], (String) pairs[i + 1]);
        }
        return form;
    }

    /**
     * Кодирует значение для передачи в адресе страницы, как это делает браузер.
     *
     * @param value строка, которая попадет в адрес после знака вопроса
     * @return закодированное значение для адреса
     */
    public static String param(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /**
     * Проверяет фразу на странице; при расхождении выводит видимый текст страницы целиком.
     *
     * @param page страница, в видимом тексте которой ищется фраза
     * @param phrase фраза, которая должна найтись в видимом тексте страницы
     */
    public static void shows(Page page, String phrase) {
        assertTrue(page.contains(phrase), () -> "Страница " + page.path + " (код " + page.status + ") не содержит «"
                + phrase + "». Текст страницы: " + text(page));
    }

    /**
     * Проверяет, что фразы на странице нет; при расхождении выводит видимый текст страницы целиком.
     *
     * @param page страница, в видимом тексте которой ищется фраза
     * @param phrase фраза, которой не должно быть в видимом тексте страницы
     */
    public static void lacks(Page page, String phrase) {
        assertFalse(page.contains(phrase), () -> "Страница " + page.path + " (код " + page.status + ") содержит «"
                + phrase + "», а не должна. Текст страницы: " + text(page));
    }

    /**
     * Текст сообщения об успешном действии после перехода между страницами: его контроллер кладет во flash-атрибут
     * success. Так проверяется и отсутствие сообщения, когда данные не изменились.
     *
     * @param page страница, открытая после перенаправления
     * @return текст сообщения или null, если сообщения нет
     */
    public static String success(Page page) {
        return message(page, SUCCESS);
    }

    /**
     * Текст сообщения об отказе после перехода между страницами: его контроллер кладет во flash-атрибут error.
     *
     * @param page страница, открытая после перенаправления
     * @return текст отказа или null, если сообщения нет
     */
    public static String error(Page page) {
        return message(page, ERROR);
    }

    /**
     * Текст внутри сообщения-предупреждения нужного вида на странице.
     *
     * @param page страница с блоком сообщений fragments/messages
     * @param kind образец открывающего тега блока и элемента span с текстом внутри него
     * @return текст сообщения с одиночными пробелами или null, если блока такого вида на странице нет
     */
    private static String message(Page page, Pattern kind) {
        Matcher block = kind.matcher(page.html);
        return block.find() ? SPACE.matcher(block.group(1)).replaceAll(" ").trim() : null;
    }

    /**
     * Видимый текст страницы, обрезанный до 2000 знаков: целиком он нужен только в сообщении о сбое проверки.
     *
     * @param page страница, видимый текст которой читается
     * @return первые 2000 знаков видимого текста страницы
     */
    private static String text(Page page) {
        String text = page.text();
        return text.substring(0, Math.min(text.length(), 2000));
    }

}
