package com.sportrental.controller;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Страница ошибки 403. На нее Spring Security передает запрос, остановленный из-за роли:
 * пользователь вошел, но его роль не позволяет открыть адрес или выполнить действие.
 * Пользователь без входа вместо этого перенаправляется на страницу входа.
 * Адрес открыт для любого метода запроса, потому что переносится и заблокированный POST.
 */
@Controller
public class ErrorPageController {

    /** Создает контроллер страницы ошибки 403. */
    public ErrorPageController() {
    }

    /**
     * Показывает страницу ошибки 403 по адресу {@code /error/403}. Сюда Spring Security передает запрос любого
     * метода, когда роль вошедшего пользователя не позволяет открыть адрес или выполнить действие. В модель
     * добавляются код статуса 403 и текст пояснения, ответ имеет статус 403.
     *
     * @param model модель, в которую добавляются код статуса 403 и текст пояснения
     * @return имя шаблона error/403 — страница «Доступ запрещен»
     */
    @RequestMapping("/error/403")
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public String forbidden(Model model) {
        model.addAttribute("status", HttpStatus.FORBIDDEN.value());
        model.addAttribute("message", "У вашей роли нет доступа к этой странице или действию.");
        return "error/403";
    }

}
