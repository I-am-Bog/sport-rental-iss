package com.sportrental.validation;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;
import java.util.regex.Pattern;

import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

/**
 * Проверка «только буквы» для полей с ФИО: разрешены буквы кириллицы и латиницы, пробелы
 * между словами и дефис (двойные фамилии). Цифры и знаки препинания не проходят.
 */
@Documented
@Target({FIELD, PARAMETER})
@Retention(RUNTIME)
@Constraint(validatedBy = LettersOnly.Validator.class)
public @interface LettersOnly {

    /**
     * Сообщение выводится под полем, если в значении есть посторонние символы.
     *
     * @return текст сообщения под полем
     */
    String message() default "Можно вводить только буквы, пробелы и дефис";

    /**
     * Может ли значение быть пустым. Обязательность поля задается отдельно аннотацией NotBlank.
     *
     * @return истина, если пустое значение проходит проверку
     */
    boolean allowEmpty() default true;

    /**
     * Группы проверки, в которых работает ограничение. Ограничение не привязано к группам.
     *
     * @return пустой список: ограничение работает во всех группах
     */
    Class<?>[] groups() default {};

    /**
     * Дополнительные данные ограничения, помечающие его для обработчиков сообщений.
     *
     * @return пустой список: дополнительные данные не заданы
     */
    Class<? extends Payload>[] payload() default {};

    /** Проверяющий: пустое значение допустимо, только если разрешено, иначе сверяется с шаблоном букв. */
    class Validator implements ConstraintValidator<LettersOnly, String> {

        private static final Pattern ALLOWED = Pattern.compile("[A-Za-zА-Яа-яЁё\\- ]+");

        private boolean allowEmpty = true;

        /** Создает проверяющего; разрешение пустых значений берется из аннотации при настройке. */
        public Validator() {
        }

        @Override
        public void initialize(LettersOnly annotation) {
            allowEmpty = annotation.allowEmpty();
        }

        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            if (value == null || value.isBlank()) {
                return allowEmpty;
            }
            return ALLOWED.matcher(value).matches();
        }

    }

}
