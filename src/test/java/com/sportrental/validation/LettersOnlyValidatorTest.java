package com.sportrental.validation;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Проверка ограничения «только буквы» для полей с ФИО: кириллица и латиница, пробелы
 * и дефис проходят, цифры и знаки препинания — нет.
 */
class LettersOnlyValidatorTest {

    private static final String MESSAGE = "Можно вводить только буквы, пробелы и дефис";

    /** Форма с полями ФИО, как в регистрации клиента и в карточке сотрудника. */
    static class Form {

        @LettersOnly
        String name;

        @LettersOnly(allowEmpty = false)
        String required;
    }

    /**
     * Читает отражением с поля формы Form аннотацию LettersOnly.
     *
     * @param required истина, если нужна аннотация обязательного поля required, иначе поля name
     * @return аннотация LettersOnly заданного поля
     * @throws NoSuchFieldException если у класса Form нет такого поля
     */
    private static LettersOnly annotation(boolean required) throws NoSuchFieldException {
        return Form.class.getDeclaredField(required ? "required" : "name").getAnnotation(LettersOnly.class);
    }

    /**
     * Проверяющий, настроенный аннотацией формы: при allowEmpty пустое значение допустимо.
     *
     * @param allowEmpty истина, если пустые значения должны проходить проверку
     * @return проверяющий, настроенный аннотацией поля формы
     * @throws NoSuchFieldException если у класса Form нет нужного поля
     */
    private static LettersOnly.Validator validator(boolean allowEmpty) throws NoSuchFieldException {
        LettersOnly.Validator validator = new LettersOnly.Validator();
        validator.initialize(annotation(!allowEmpty));
        return validator;
    }

    /**
     * Собирает сообщения о нарушениях в отсортированный список, чтобы результат не зависел от порядка проверки полей.
     *
     * @param violations нарушения, которые вернул проверяющий Bean Validation
     * @return тексты сообщений по алфавиту
     */
    private static List<String> messages(Set<ConstraintViolation<Form>> violations) {
        return violations.stream().map(ConstraintViolation::getMessage).sorted().toList();
    }

    /** Группа тестов «допустимые значения». */
    @Nested
    @DisplayName("допустимые значения")
    class Allowed {

        /**
         * Проверяет, что значение из набора проходит ограничение «только буквы»: имена кириллицей и латиницей, с
         * пробелами, дефисами и пробелами по краям.
         *
         * @param name значение из набора допустимых имен
         * @throws NoSuchFieldException если у класса Form нет поля name
         */
        @ParameterizedTest(name = "«{0}»")
        @ValueSource(strings = {
                "Иванов", "Иванов Пётр Сергеевич", "ёжик", "Ёлкина", "Smith", "John Smith",
                "Анна-Мария", "Иванова-Петрова", "O Connor", "Jean-Luc Picard", "  Иванов  ", "Иванов   Пётр"})
        void passes(String name) throws NoSuchFieldException {
            assertTrue(validator(true).isValid(name, null), name);
        }

        /**
         * Правило одно и для обязательного поля, и для необязательного.
         *
         * @throws NoSuchFieldException если у класса Form нет нужного поля
         */
        @Test
        @DisplayName("правило одно и для обязательного поля, и для необязательного")
        void sameRule() throws NoSuchFieldException {
            assertTrue(validator(false).isValid("Иванов-Пётров", null));
            assertFalse(validator(false).isValid("Иванов-Пётров1", null));
        }
    }

    /** Группа тестов «недопустимые значения». */
    @Nested
    @DisplayName("недопустимые значения")
    class Rejected {

        /**
         * Проверяет, что значение из набора отклоняется при обоих настройках аннотации: с цифрой, знаком препинания,
         * подчеркиванием, буквой другого алфавита, неразрывным пробелом, табуляцией, переводом строки или смайликом
         * имя не проходит и с разрешенными, и с запрещенными пустыми значениями.
         *
         * @param name значение из набора недопустимых значений
         * @throws NoSuchFieldException если у класса Form нет полей name и required
         */
        @ParameterizedTest(name = "«{0}»")
        @ValueSource(strings = {
                "Иванов1", "Иванов!", "Иванов_Пётр", "Smith.", "O'Neill", "Иванова, Петрова",
                "Ёлкина Ё. Ё.", "Żółć", "Łukasz", "Иванов\u00A0Пётр", "Иванов\tПётр", "Иванов\nПётр", "😎",
                "Иванов+Пётр"})
        void fails(String name) throws NoSuchFieldException {
            assertFalse(validator(true).isValid(name, null), name);
            assertFalse(validator(false).isValid(name, null), name);
        }

        /**
         * Пустое значение проходит, только если это разрешено.
         *
         * @throws NoSuchFieldException если у класса Form нет нужного поля
         */
        @Test
        @DisplayName("пустое значение проходит, только если это разрешено")
        void empty() throws NoSuchFieldException {
            assertTrue(validator(true).isValid(null, null));
            assertTrue(validator(true).isValid("", null));
            assertTrue(validator(true).isValid("   ", null));

            assertFalse(validator(false).isValid(null, null));
            assertFalse(validator(false).isValid("", null));
            assertFalse(validator(false).isValid("   ", null));
        }
    }

    /** Группа тестов «проверка средствами Bean Validation». */
    @Nested
    @DisplayName("проверка средствами Bean Validation")
    class Bean {

        private final Validator bean;

        /**
         * Создает группу тестов с проверяющим Bean Validation по умолчанию; фабрика закрывается сразу после получения
         * проверяющего.
         */
        Bean() {
            try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
                bean = factory.getValidator();
            }
        }

        /** Верно заполненная форма ошибок не дает. */
        @Test
        @DisplayName("верно заполненная форма ошибок не дает")
        void valid() {
            Form form = new Form();
            form.name = "Иванов Пётр Сергеевич";
            form.required = "Иванов";
            assertTrue(bean.validate(form).isEmpty());
        }

        /** Под полем с посторонними символами выводится сообщение ограничения. */
        @Test
        @DisplayName("под полем с посторонними символами выводится сообщение ограничения")
        void invalid() {
            Form form = new Form();
            form.name = "Иванов Пётр 1";
            form.required = "Иванов";
            assertEquals(List.of(MESSAGE), messages(bean.validate(form)));
        }

        /** Обязательное поле не может быть пустым, необязательное может. */
        @Test
        @DisplayName("обязательное поле не может быть пустым, необязательное может")
        void required() {
            Form form = new Form();
            form.name = null;
            form.required = "   ";
            assertEquals(List.of(MESSAGE), messages(bean.validate(form)));

            Form optional = new Form();
            optional.name = "";
            optional.required = "Иванов";
            assertTrue(bean.validate(optional).isEmpty());
        }

        /** Под каждым неверным полем выводится свое сообщение. */
        @Test
        @DisplayName("под каждым неверным полем выводится свое сообщение")
        void everyField() {
            Form form = new Form();
            form.name = "Иванов1";
            form.required = "Иванов 2";
            assertEquals(List.of(MESSAGE, MESSAGE), messages(bean.validate(form)));
        }
    }

    /**
     * Настройки аннотации читаются в том виде, в каком заданы.
     *
     * @throws NoSuchFieldException если у класса Form нет поля name или required
     */
    @Test
    @DisplayName("настройки аннотации читаются в том виде, в каком заданы")
    void annotation() throws NoSuchFieldException {
        LettersOnly defaults = annotation(false);
        assertEquals(MESSAGE, defaults.message());
        assertTrue(defaults.allowEmpty());
        assertEquals(0, defaults.groups().length);
        assertEquals(0, defaults.payload().length);

        assertFalse(annotation(true).allowEmpty());
    }

}
