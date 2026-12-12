package com.sportrental.service;

import com.sportrental.testsupport.TestClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Проверка защиты от подбора пароля: после пяти неудач подряд вход с логина закрывается
 * на 15 минут, счетчик сбрасывается после успешного входа, а устаревшие записи удаляются.
 */
class LoginAttemptServiceTest {

    /** Параметры приложения: 5 попыток, блокировка на 15 минут. */
    private static final int MAX_ATTEMPTS = 5;
    private static final long BLOCK_MINUTES = 15;
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 10, 10, 0);

    private TestClock clock;
    private LoginAttemptService service;

    /**
     * Создает проверяемую службу защиты от подбора пароля с пятью попытками и блокировкой на 15 минут; время служба
     * берет с часов, остановленных на 10:00 10 декабря 2026 года.
     */
    @BeforeEach
    void setUp() {
        clock = new TestClock(START);
        service = new LoginAttemptService(new AppTime(clock), MAX_ATTEMPTS, BLOCK_MINUTES);
    }

    /**
     * Регистрирует заданное число неудачных попыток входа подряд для одного логина.
     *
     * @param login логин, для которого считаются неудачи
     * @param times число неудачных попыток подряд
     */
    private void fail(String login, int times) {
        for (int i = 0; i < times; i++) {
            service.failed(login);
        }
    }

    /**
     * Читает через отражение внутреннюю таблицу службы — соответствие «логин — запись о неудачных попытках».
     *
     * @return внутренняя таблица службы с записями о попытках входа
     */
    @SuppressWarnings("unchecked")
    private Map<String, ?> table() {
        return (Map<String, ?>) ReflectionTestUtils.getField(service, "attempts");
    }

    /** Группа тестов «подсчет неудач». */
    @Nested
    @DisplayName("подсчет неудач")
    class Counting {

        /** Без неудач вход открыт. */
        @Test
        @DisplayName("без неудач вход открыт")
        void notBlockedInitially() {
            assertFalse(service.isBlocked("admin"));
            assertEquals(0, service.minutesLeft("admin"));
        }

        /** Вход закрывается только на пятой неудаче подряд. */
        @Test
        @DisplayName("вход закрывается только на пятой неудаче подряд")
        void blockedAfterMaxFailures() {
            fail("admin", MAX_ATTEMPTS - 1);
            assertFalse(service.isBlocked("admin"));
            assertEquals(0, service.minutesLeft("admin"));

            service.failed("admin");
            assertTrue(service.isBlocked("admin"));
            assertEquals(15, service.minutesLeft("admin"));
        }

        /** Блокировка длится 15 минут и снимается сама. */
        @Test
        @DisplayName("блокировка длится 15 минут и снимается сама")
        void blockEnds() {
            fail("admin", MAX_ATTEMPTS);
            clock.advanceMinutes(14);
            assertTrue(service.isBlocked("admin"));
            assertEquals(1, service.minutesLeft("admin"));

            clock.advanceMinutes(1);
            assertFalse(service.isBlocked("admin"));
            assertEquals(0, service.minutesLeft("admin"));
        }

        /** Неудачи во время блокировки не продлевают ее. */
        @Test
        @DisplayName("неудачи во время блокировки не продлевают ее")
        void blockedLoginNotCounted() {
            fail("admin", MAX_ATTEMPTS);
            clock.advanceMinutes(5);
            fail("admin", 3);
            clock.advanceMinutes(10);
            assertFalse(service.isBlocked("admin"));
        }

        /** После блокировки подсчет начинается заново. */
        @Test
        @DisplayName("после блокировки подсчет начинается заново")
        void newSeriesAfterBlock() {
            fail("admin", MAX_ATTEMPTS);
            clock.advanceMinutes(BLOCK_MINUTES + 1);
            fail("admin", MAX_ATTEMPTS - 1);
            assertFalse(service.isBlocked("admin"));
            service.failed("admin");
            assertTrue(service.isBlocked("admin"));
        }

        /** Неудачи считаются для каждого логина отдельно. */
        @Test
        @DisplayName("неудачи считаются для каждого логина отдельно")
        void separateLogins() {
            fail("admin", MAX_ATTEMPTS);
            assertFalse(service.isBlocked("client"));
            assertEquals(0, service.minutesLeft("client"));
        }
    }

    /** Группа тестов «сброс счетчика». */
    @Nested
    @DisplayName("сброс счетчика")
    class Resetting {

        /** Успешный вход сбрасывает неудачи. */
        @Test
        @DisplayName("успешный вход сбрасывает неудачи")
        void successResets() {
            fail("admin", MAX_ATTEMPTS - 1);
            service.succeeded(" ADMIN ");
            fail("admin", MAX_ATTEMPTS - 1);
            assertFalse(service.isBlocked("admin"));
            service.failed("admin");
            assertTrue(service.isBlocked("admin"));
        }

        /** Пауза длиннее блокировки начинает новую серию. */
        @Test
        @DisplayName("пауза длиннее блокировки начинает новую серию")
        void staleSeries() {
            fail("admin", 2);
            clock.advanceMinutes(BLOCK_MINUTES + 1);
            fail("admin", MAX_ATTEMPTS - 1);
            assertFalse(service.isBlocked("admin"));
            service.failed("admin");
            assertTrue(service.isBlocked("admin"));
        }

        /** Пауза ровно в 15 минут серию не прерывает. */
        @Test
        @DisplayName("пауза ровно в 15 минут серию не прерывает")
        void notStaleAtBoundary() {
            fail("admin", 2);
            clock.advanceMinutes(BLOCK_MINUTES);
            service.failed("admin");
            assertFalse(service.isBlocked("admin"));
            fail("admin", 2);
            assertTrue(service.isBlocked("admin"));
        }

        /** Успешный вход по незнакомому логину ничего не ломает. */
        @Test
        @DisplayName("успешный вход по незнакомому логину ничего не ломает")
        void unknownLogin() {
            service.succeeded("nobody");
            assertFalse(service.isBlocked("nobody"));
        }
    }

    /** Группа тестов «имена логинов и настройки». */
    @Nested
    @DisplayName("имена логинов и настройки")
    class Names {

        /** Регистр и пробелы в логине не помогают обойти подсчет. */
        @Test
        @DisplayName("регистр и пробелы в логине не помогают обойти подсчет")
        void caseInsensitive() {
            service.failed(" Admin ");
            service.failed("ADMIN");
            service.failed("admin");
            service.failed("aDmIn");
            assertFalse(service.isBlocked(" AdMiN "));
            service.failed("Admin ");
            assertTrue(service.isBlocked("aDmIn"));
            assertEquals(15, service.minutesLeft("ADMIN "));
        }

        /** Пустой логин учитывается как пустая строка. */
        @Test
        @DisplayName("пустой логин учитывается как пустая строка")
        void emptyLogin() {
            fail(null, MAX_ATTEMPTS);
            assertTrue(service.isBlocked(null));
            assertTrue(service.isBlocked(""));
            assertEquals(15, service.minutesLeft(""));
        }

        /** Некорректные настройки заменяются минимальными: 1 попытка и 1 минута. */
        @Test
        @DisplayName("некорректные настройки заменяются минимальными: 1 попытка и 1 минута")
        void settingsClamped() {
            service = new LoginAttemptService(new AppTime(clock), 0, -5);
            service.failed("admin");
            assertTrue(service.isBlocked("admin"));
            assertEquals(1, service.minutesLeft("admin"));
        }
    }

    /** При 10 000 записей устаревшие и отслужившие блокировки удаляются, действующие остаются. */
    @Test
    @DisplayName("при 10 000 записей устаревшие и отслужившие блокировки удаляются, действующие остаются")
    void forgetStale() {
        service.failed("stale-old");
        clock.advanceMinutes(BLOCK_MINUTES + 1);

        fail("finished-block", MAX_ATTEMPTS);
        clock.advanceMinutes(BLOCK_MINUTES + 1);

        service.failed("fresh");
        fail("active-block", MAX_ATTEMPTS);
        for (int i = 0; i < 9_996; i++) {
            service.failed("user-" + i);
        }

        assertEquals(9_998, table().size());
        assertFalse(table().containsKey("stale-old"));
        assertFalse(table().containsKey("finished-block"));
        assertTrue(table().containsKey("fresh"));
        assertTrue(table().containsKey("active-block"));
        assertTrue(table().containsKey("user-0"));
        assertTrue(service.isBlocked("active-block"));

        // пока записей меньше 10 000, очистка не запускается
        service.failed("user-next");
        assertEquals(9_999, table().size());
        service.failed("user-last");
        assertEquals(10_000, table().size());
    }

    /** Неудачи с интервалом укладываются в срок: 5 неудач с паузой в минуту закрывают вход на 15 минут. */
    @Test
    @DisplayName("неудачи с интервалом укладываются в срок: 5 неудач с паузой в минуту закрывают вход на 15 минут")
    void spacedFailures() {
        for (int i = 0; i < MAX_ATTEMPTS; i++) {
            clock.advanceMinutes(1);
            service.failed("admin");
        }
        assertTrue(service.isBlocked("admin"));
        clock.advance(Duration.ofSeconds(14 * 60 + 59));
        assertTrue(service.isBlocked("admin"));
        clock.advance(Duration.ofSeconds(1));
        assertFalse(service.isBlocked("admin"));
    }

}
