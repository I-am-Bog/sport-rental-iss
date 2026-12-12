package com.sportrental.service;

import com.sportrental.model.Rental;
import com.sportrental.model.Role;
import com.sportrental.repository.PaymentRepository;
import com.sportrental.repository.RentalRepository;
import com.sportrental.repository.UserRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Статистика за выбранный период: число пользователей, среднее время аренды, выручка
 * и популярные категории для диаграммы. Администратор видит все показатели,
 * сотруднику доступны среднее время аренды и диаграмма категорий.
 */
@Service
public class StatisticsService {

    /** Период по умолчанию в днях, включая сегодняшний. */
    public static final int DEFAULT_PERIOD_DAYS = 30;

    private static final int MINUTES_PER_HOUR = 60;

    private final RentalRepository rentalRepository;
    private final UserRepository userRepository;
    private final PaymentRepository paymentRepository;

    /**
     * Создает службу статистики.
     *
     * @param rentalRepository хранилище аренд, по нему считаются средняя длительность и популярность категорий
     * @param userRepository хранилище учетных записей, по нему проверяется роль администратора и считается число
     *          пользователей
     * @param paymentRepository хранилище платежей, по нему считается выручка за период
     */
    public StatisticsService(RentalRepository rentalRepository,
                             UserRepository userRepository,
                             PaymentRepository paymentRepository) {
        this.rentalRepository = rentalRepository;
        this.userRepository = userRepository;
        this.paymentRepository = paymentRepository;
    }

    /**
     * Показатели за период с from по to включительно. Поля userCount и revenue заполняются
     * только для администратора, у сотрудника они остаются null и не показываются на странице.
     *
     * @param from первый день периода
     * @param to последний день периода, он включается в период
     * @param userCount число учетных записей пользователей; null, если показатели собраны для сотрудника
     * @param averageMinutes средняя длительность завершенных аренд в минутах, округленная до целого; null, если
     *          завершенных аренд за период нет
     * @param revenue выручка — сумма платежей за период; null, если показатели собраны для сотрудника
     * @param categories строки диаграммы популярных категорий в порядке убывания числа аренд
     */
    public record Summary(LocalDate from, LocalDate to,
                          Long userCount, Long averageMinutes, BigDecimal revenue,
                          List<CategoryCount> categories) {
    }

    /**
     * Строка диаграммы: категория и число аренд, начавшихся в периоде.
     *
     * @param category название категории
     * @param rentals число аренд единиц этой категории, начавшихся в периоде; истекшие брони не считаются
     */
    public record CategoryCount(String category, long rentals) {
    }

    /**
     * Собирает показатели за период с from по to включительно; границы периода превращаются в интервал времени от
     * начала первых суток до начала суток, следующих за последним днем. По роли пользователя решается, читать ли
     * число учетных записей и выручку: их видит только администратор. Средняя длительность считается по завершенным
     * арендам, возвращенным в периоде, а диаграмма категорий — по арендам, начавшимся в периоде, без истекших броней.
     *
     * @param from первый день периода
     * @param to последний день периода, он включается в период
     * @param login логин вошедшего пользователя; по нему проверяется роль администратора
     * @return показатели за период; у сотрудника поля userCount и revenue равны null, без завершенных аренд
     *          averageMinutes равен null
     */
    @Transactional(readOnly = true)
    @PreAuthorize("hasAnyRole('STAFF','ADMIN')")
    public Summary collect(LocalDate from, LocalDate to, String login) {
        // верхняя граница не включается, поэтому берется начало следующих суток
        LocalDateTime fromTime = from.atStartOfDay();
        LocalDateTime toTime = to.plusDays(1).atStartOfDay();
        boolean fullAccess = userRepository.findByLogin(UserService.normalizeLogin(login))
                .map(user -> user.hasRole(Role.ADMIN))
                .orElse(false);

        Long userCount = fullAccess ? userRepository.count() : null;
        BigDecimal revenue = null;
        if (fullAccess) {
            // сумма пустого набора платежей приходит как null
            BigDecimal sum = paymentRepository.sumAmountBetween(fromTime, toTime);
            revenue = sum == null ? BigDecimal.ZERO : sum;
        }

        Long averageMinutes = null;
        List<Object[]> durations = rentalRepository.findStartAndEndByStatus(
                Rental.Status.RETURNED, fromTime, toTime);
        if (!durations.isEmpty()) {
            long total = 0;
            for (Object[] row : durations) {
                total += Duration.between((LocalDateTime) row[0], (LocalDateTime) row[1]).toMinutes();
            }
            averageMinutes = Math.round((double) total / durations.size());
        }

        // истекшие брони арендами не считаются: инвентарь по ним не выдавался
        List<CategoryCount> categories = new ArrayList<>();
        for (RentalRepository.CategoryCount row : rentalRepository.countRentalsByCategory(fromTime, toTime,
                Rental.Status.EXPIRED)) {
            categories.add(new CategoryCount(row.getCategory(), row.getRentals()));
        }
        return new Summary(from, to, userCount, averageMinutes, revenue, categories);
    }

    /**
     * Среднее время в виде «12 ч 30 мин», если есть завершенные аренды.
     *
     * @param minutes число минут средней длительности аренды; null, если завершенных аренд нет
     * @return строка вида «12 ч 30 мин»; «нет данных», если передан null
     */
    public static String formatDuration(Long minutes) {
        if (minutes == null) {
            return "нет данных";
        }
        return minutes / MINUTES_PER_HOUR + " ч " + minutes % MINUTES_PER_HOUR + " мин";
    }

}
