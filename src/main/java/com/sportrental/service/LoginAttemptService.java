package com.sportrental.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Защита входа: подсчет неудачных попыток по логину. После заданного числа неверных паролей
 * подряд вход с этого логина закрывается на несколько минут, даже если пароль верный.
 * Счетчик сбрасывается после успешного входа и по истечении блокировки.
 *
 * <p>Попытки хранятся в памяти приложения, поэтому после перезапуска подсчет начинается заново.
 * Для учебной системы этого достаточно, внешний сервис хранения не требуется.</p>
 */
@Service
public class LoginAttemptService {

    /** Запись о попытках одного логина: число неудач, время последней из них и конец блокировки. */
    private record Attempts(int failures, LocalDateTime last, LocalDateTime blockedUntil) {
    }

    /** После такого числа неудач подряд логин блокируется. */
    private final int maxAttempts;

    /** На сколько минут закрывается вход и столько же длится серия неудач. */
    private final Duration block;

    private final AppTime time;

    private final Map<String, Attempts> attempts = new ConcurrentHashMap<>();

    /**
     * Создает службу подсчета неудачных попыток. Значения настроек меньше единицы заменяются минимальными: одна
     * попытка и одна минута.
     *
     * @param time общий источник времени приложения
     * @param maxAttempts после какого числа неудач подряд логин блокируется, по умолчанию 5
     * @param blockMinutes на сколько минут закрывается вход, по умолчанию 15
     */
    public LoginAttemptService(AppTime time,
                               @Value("${app.security.max-failed-attempts:5}") int maxAttempts,
                               @Value("${app.security.block-minutes:15}") long blockMinutes) {
        this.time = time;
        this.maxAttempts = Math.max(maxAttempts, 1);
        this.block = Duration.ofMinutes(Math.max(blockMinutes, 1));
    }

    /**
     * Регистрирует неудачную попытку входа с указанным логином.
     *
     * @param login логин в любом регистре; может быть null, тогда попытка считается с пустым логином
     */
    public void failed(String login) {
        LocalDateTime now = time.now();
        attempts.compute(normalize(login), (key, previous) -> {
            boolean finishedBlock = previous != null && previous.blockedUntil() != null
                    && !now.isBefore(previous.blockedUntil());
            boolean stale = previous != null && previous.last().plus(block).isBefore(now);
            if (previous == null || finishedBlock || stale) {
                // новая серия: попыток еще не было, блокировка закончилась или старые попытки устарели;
                // если разрешена одна попытка, то первая же неудача закрывает вход
                return new Attempts(1, now, maxAttempts <= 1 ? now.plus(block) : null);
            }
            if (previous.blockedUntil() != null) {
                return previous;
            }
            int failures = previous.failures() + 1;
            return new Attempts(failures, now, failures >= maxAttempts ? now.plus(block) : null);
        });
        forgetStale();
    }

    /**
     * Успешный вход сбрасывает счетчик неудач.
     *
     * @param login логин в любом регистре, по нему удаляется запись о попытках
     */
    public void succeeded(String login) {
        attempts.remove(normalize(login));
    }

    /**
     * Закрыт ли сейчас вход с этим логином из-за числа неудачных попыток.
     *
     * @param login логин в любом регистре; может быть null
     * @return true, если блокировка действует в текущий момент; false, если попыток не было или блокировка уже
     *          закончилась
     */
    public boolean isBlocked(String login) {
        Attempts current = attempts.get(normalize(login));
        return current != null && current.blockedUntil() != null && time.now().isBefore(current.blockedUntil());
    }

    /**
     * Сколько целых минут осталось до конца блокировки; для сообщения на странице входа.
     *
     * @param login логин в любом регистре; может быть null
     * @return число минут до конца блокировки, пока она действует, не меньше одного; 0, если логин не заблокирован
     */
    public long minutesLeft(String login) {
        Attempts current = attempts.get(normalize(login));
        if (current == null || current.blockedUntil() == null) {
            return 0;
        }
        long seconds = Duration.between(time.now(), current.blockedUntil()).getSeconds();
        return seconds <= 0 ? 0 : Math.max(1, (seconds + 59) / 60);
    }

    /**
     * Логин приводится к нижнему регистру, как и при входе, чтобы вариант регистра не обходил подсчет.
     *
     * @param login логин в любом регистре; может быть null
     * @return логин без пробелов по краям и в нижнем регистре; пустая строка, если передан null
     */
    private static String normalize(String login) {
        return login == null ? "" : login.trim().toLowerCase(Locale.ROOT);
    }

    /** Не дает таблице попыток расти без предела: устаревшие записи удаляются. */
    private void forgetStale() {
        if (attempts.size() < 10_000) {
            return;
        }
        LocalDateTime now = time.now();
        attempts.values().removeIf(attempt -> attempt.blockedUntil() != null
                ? !now.isBefore(attempt.blockedUntil())
                : attempt.last().plus(block).isBefore(now));
    }

}
