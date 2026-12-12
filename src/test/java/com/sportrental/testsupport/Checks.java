package com.sportrental.testsupport;

import com.sportrental.exception.ItemNotAvailableException;
import com.sportrental.exception.OperationNotAllowedException;
import com.sportrental.exception.ResourceNotFoundException;
import org.junit.jupiter.api.function.Executable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Сокращенные проверки того, что действие не выполнено и пользователь увидит нужный текст.
 * Исключения сервисов предназначены для показа на странице, поэтому проверяется не только тип,
 * но и сообщение целиком.
 */
public final class Checks {

    /** Закрытый конструктор: проверки статические, экземпляры класса не создаются. */
    private Checks() {
    }

    /**
     * Действие нарушает правило предметной области, текст правила совпадает с ожидаемым.
     *
     * @param message текст сообщения, который ожидается у исключения
     * @param action код, который должен выбросить исключение
     * @return выброшенное исключение с уже проверенным текстом сообщения
     */
    public static OperationNotAllowedException refused(String message, Executable action) {
        OperationNotAllowedException ex = assertThrows(OperationNotAllowedException.class, action);
        assertEquals(message, ex.getMessage());
        return ex;
    }

    /**
     * Единицу инвентаря нельзя арендовать, текст отказа совпадает с ожидаемым.
     *
     * @param message текст сообщения, который ожидается у исключения
     * @param action код, который должен выбросить исключение
     * @return исключение о том, что единицу инвентаря нельзя арендовать
     */
    public static ItemNotAvailableException notAvailable(String message, Executable action) {
        ItemNotAvailableException ex = assertThrows(ItemNotAvailableException.class, action);
        assertEquals(message, ex.getMessage());
        return ex;
    }

    /**
     * Запись не найдена, текст сообщения совпадает с ожидаемым.
     *
     * @param message текст сообщения, который ожидается у исключения
     * @param action код, который должен выбросить исключение
     * @return исключение о ненайденной записи
     */
    public static ResourceNotFoundException notFound(String message, Executable action) {
        ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class, action);
        assertEquals(message, ex.getMessage());
        return ex;
    }

}
