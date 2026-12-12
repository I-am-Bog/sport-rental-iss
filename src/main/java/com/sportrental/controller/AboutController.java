package com.sportrental.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Страница «Об авторе». Данные берутся из настроек приложения (ключи app.author.*), поэтому
 * чтобы заполнить страницу, не нужно менять код. Страница открыта всем, включая гостей.
 */
@Controller
public class AboutController {

    private final String fullName;
    private final String group;
    private final String contacts;
    private final String experience;
    private final String workStart;
    private final String workFinish;

    /**
     * Создает контроллер страницы «Об авторе». Все строки приходят из настроек приложения и равны пустой строке, пока
     * настройка не задана.
     *
     * @param fullName фамилия, имя и отчество автора из настройки {@code app.author.full-name}
     * @param group группа и учебное заведение из настройки {@code app.author.group}
     * @param contacts контактные данные автора из настройки {@code app.author.contacts}
     * @param experience опыт работы с технологиями проекта из настройки {@code app.author.experience}
     * @param workStart дата начала работы над проектом из настройки {@code app.author.work-start}
     * @param workFinish дата завершения работы над проектом из настройки {@code app.author.work-finish}
     */
    public AboutController(@Value("${app.author.full-name:}") String fullName,
                           @Value("${app.author.group:}") String group,
                           @Value("${app.author.contacts:}") String contacts,
                           @Value("${app.author.experience:}") String experience,
                           @Value("${app.author.work-start:}") String workStart,
                           @Value("${app.author.work-finish:}") String workFinish) {
        this.fullName = fullName;
        this.group = group;
        this.contacts = contacts;
        this.experience = experience;
        this.workStart = workStart;
        this.workFinish = workFinish;
    }

    /**
     * Открывает страницу «Об авторе» по адресу {@code /about} (GET); она доступна всем, включая гостей. В модель
     * передаются данные автора из настроек приложения, а вместо незаполненной настройки шаблон выводит «Не указано».
     *
     * @param model модель, в которую добавляются данные автора: ФИО, группа, контакты, опыт работы и даты работы
     * @return имя шаблона about — страница «Об авторе»
     */
    @GetMapping("/about")
    public String about(Model model) {
        model.addAttribute("fullName", fullName);
        model.addAttribute("group", group);
        model.addAttribute("contacts", contacts);
        model.addAttribute("experience", experience);
        model.addAttribute("workStart", workStart);
        model.addAttribute("workFinish", workFinish);
        return "about";
    }

}
