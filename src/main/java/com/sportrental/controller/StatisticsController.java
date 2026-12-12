package com.sportrental.controller;

import com.sportrental.service.AppTime;
import com.sportrental.service.StatisticsService;
import com.sportrental.service.StatisticsService.Summary;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.security.Principal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * Статистика за период: число пользователей, среднее время аренды, выручка и популярность
 * категорий с диаграммой. Сотрудник видит только среднее время и диаграмму, администратор — всё.
 * Текущая дата берется из общего источника времени приложения.
 */
@Controller
public class StatisticsController {

    private final StatisticsService statisticsService;
    private final AppTime time;

    /**
     * Создает контроллер страницы статистики.
     *
     * @param statisticsService служба статистики: собирает показатели за период
     * @param time общий источник времени приложения: дает текущую дату для периода по умолчанию
     */
    public StatisticsController(StatisticsService statisticsService, AppTime time) {
        this.statisticsService = statisticsService;
        this.time = time;
    }

    /**
     * Параметры from и to — даты в формате ГГГГ-ММ-ДД. Неверные даты не вызывают ошибку 400,
     * а заменяются периодом по умолчанию с пояснением на странице. Пустые поля (форма отправлена
     * без дат) тоже открывают период по умолчанию, но уже без пояснения.
     *
     * @param from дата начала периода; пустая или неверная дата заменяется началом последних 30 дней
     * @param to дата конца периода; пустая или неверная дата заменяется текущей датой, а если она раньше начала, даты
     *          меняются местами
     * @param principal вошедший пользователь: администратору показываются все показатели, сотруднику — только среднее
     *          время аренды и диаграмма категорий
     * @param model модель, в которую добавляются показатели периода, текст пояснения и среднее время аренды
     * @return имя шаблона statistics — страница статистики
     */
    @GetMapping("/statistics")
    public String statistics(@RequestParam(required = false) String from,
                             @RequestParam(required = false) String to,
                             Principal principal,
                             Model model) {
        LocalDate today = time.today();
        LocalDate begin = parseDate(from);
        LocalDate end = parseDate(to);
        String notice = null;
        if (begin == null || end == null) {
            // пояснение выводится, только если дата была введена, но не разобралась: пустое поле —
            // обычный способ открыть период по умолчанию, и предупреждать о нем не нужно
            if (filled(from) || filled(to)) {
                notice = "Даты периода не распознаны, показаны последние "
                        + StatisticsService.DEFAULT_PERIOD_DAYS + " дней.";
            }
            begin = today.minusDays(StatisticsService.DEFAULT_PERIOD_DAYS - 1L);
            end = today;
        } else if (begin.isAfter(end)) {
            notice = "Начало периода было позже конца, даты поменяли местами.";
            LocalDate earlier = end;
            end = begin;
            begin = earlier;
        }
        Summary summary = statisticsService.collect(begin, end, principal.getName());
        model.addAttribute("summary", summary);
        model.addAttribute("notice", notice);
        model.addAttribute("averageDuration", StatisticsService.formatDuration(summary.averageMinutes()));
        model.addAttribute("periodDays", StatisticsService.DEFAULT_PERIOD_DAYS);
        return "statistics";
    }

    /**
     * Проверяет, задано ли значение даты: оно не равно null и состоит не только из пробелов.
     *
     * @param text значение из адреса страницы; может быть null, если параметра нет
     * @return true, если в значении есть хотя бы один непробельный знак; false, если параметра нет или поле пустое
     */
    private static boolean filled(String text) {
        return text != null && !text.isBlank();
    }

    /**
     * Читает дату начала или конца периода в формате ГГГГ-ММ-ДД. Пустое или неверное значение не считается ошибкой:
     * метод возвращает null, и страница показывает период по умолчанию.
     *
     * @param text дата из адреса страницы; null или пустая строка означают, что дата не задана
     * @return прочитанная дата или null, если дата не задана или не разобрана
     */
    private static LocalDate parseDate(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

}
