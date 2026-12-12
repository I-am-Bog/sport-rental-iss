package com.sportrental.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.AuthenticationException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Проверка собственных исключений приложения: тип и текст, готовый для показа пользователю. */
class ExceptionsTest {

    private static final String TEXT = "Действие недоступно";

    /** Исключения правил предметной области — непроверяемые и переносят текст без причины. */
    @Test
    @DisplayName("исключения правил предметной области — непроверяемые и переносят текст без причины")
    void runtime() {
        OperationNotAllowedException operation = new OperationNotAllowedException(TEXT);
        ResourceNotFoundException resource = new ResourceNotFoundException(TEXT);
        ItemNotAvailableException item = new ItemNotAvailableException(TEXT);

        for (RuntimeException ex : new RuntimeException[]{operation, resource, item}) {
            assertEquals(TEXT, ex.getMessage());
            assertNull(ex.getCause());
        }
        assertEquals(OperationNotAllowedException.class, operation.getClass());
        assertEquals(ResourceNotFoundException.class, resource.getClass());
        assertEquals(ItemNotAvailableException.class, item.getClass());
    }

    /** Исключение блокировки входа принадлежит Spring Security и тоже переносит текст. */
    @Test
    @DisplayName("исключение блокировки входа принадлежит Spring Security и тоже переносит текст")
    void loginBlocked() {
        LoginBlockedException ex = new LoginBlockedException(TEXT);
        assertEquals(LoginBlockedException.class, ex.getClass());
        assertEquals(AuthenticationException.class, ex.getClass().getSuperclass());
        assertEquals(TEXT, ex.getMessage());
        assertNull(ex.getCause());
    }

}
