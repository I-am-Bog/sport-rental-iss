package com.sportrental.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Проверка кодировщика паролей: хеш BCrypt с солью и отказ от паролей длиннее 72 байт. */
class SecurityConfigTest {

    private static final String PASSWORD = "correct horse";

    private final PasswordEncoder encoder = new SecurityConfig().passwordEncoder();

    /** Пароль хранится в виде хеша BCrypt, а не в открытом виде. */
    @Test
    @DisplayName("пароль хранится в виде хеша BCrypt, а не в открытом виде")
    void hashed() {
        String hash = encoder.encode(PASSWORD);
        assertEquals(60, hash.length());
        assertTrue(hash.startsWith("$2"), hash);
        assertFalse(hash.contains(PASSWORD));
        assertNotEquals(hash, encoder.encode(PASSWORD), "соль у каждого хеша своя");
    }

    /** Верный пароль подходит к хешу, неверный — нет. */
    @Test
    @DisplayName("верный пароль подходит к хешу, неверный — нет")
    void matches() {
        String hash = encoder.encode(PASSWORD);
        assertTrue(encoder.matches(PASSWORD, hash));
        assertFalse(encoder.matches("wrong horse", hash));
        assertFalse(encoder.matches(PASSWORD + " ", hash));
        assertFalse(encoder.matches("", hash));
    }

    /** Пароль длиннее 72 байт не проверяется: таково ограничение BCrypt. */
    @Test
    @DisplayName("пароль длиннее 72 байт не проверяется: таково ограничение BCrypt")
    void tooLong() {
        String hash = encoder.encode(PASSWORD);
        assertFalse(encoder.matches("a".repeat(73), hash));
        assertFalse(encoder.matches("ё".repeat(37), hash));   // 74 байта: буква «ё» занимает два байта
        assertTrue(encoder.matches("a".repeat(72), encoder.encode("a".repeat(72))));
    }

    /** Отсутствующий пароль не считается верным и не вызывает ошибки. */
    @Test
    @DisplayName("отсутствующий пароль не считается верным и не вызывает ошибки")
    void empty() {
        String hash = encoder.encode(PASSWORD);
        assertFalse(encoder.matches(null, hash));
        assertFalse(encoder.matches("", hash));
    }

}
