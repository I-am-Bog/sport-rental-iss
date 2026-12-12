package com.sportrental.controller;

import com.sportrental.exception.ItemNotAvailableException;
import com.sportrental.exception.OperationNotAllowedException;
import com.sportrental.model.Customer;
import com.sportrental.model.InventoryItem;
import com.sportrental.model.InventoryItem.Condition;
import com.sportrental.model.InventoryItem.Status;
import com.sportrental.model.Rental;
import com.sportrental.model.Role;
import com.sportrental.service.CustomerService;
import com.sportrental.service.InventoryService;
import com.sportrental.service.ListParams;
import com.sportrental.service.RentalService;
import com.sportrental.service.RentalService.Estimate;
import com.sportrental.service.UserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Аренды: история и таблица всех аренд, бронирование, оформление выдачи, прием инвентаря.
 * Контроллер принимает запрос, вызывает сервис и выбирает шаблон для ответа. Перед показом
 * страниц аренд и перед операциями закрываются истекшие брони, поэтому статус «Истекла»
 * появляется у брони сразу после окончания срока, не дожидаясь ежедневной задачи.
 */
@Controller
public class RentalController {

    /** Сообщение после любого изменения данных: одно и то же на всех страницах системы. */
    private static final String SAVED = "Изменения сохранены";

    /** Разрешенные столбцы сортировки таблицы: ключ из адреса и путь в запросе JPQL. */
    private static final Map<String, String> SORTS = Map.of(
            "start", "r.startTime",
            "end", "r.plannedEnd",
            "returned", "r.actualEnd",
            "customer", "c.fullName",
            "item", "i.name",
            "status", "r.status",
            "cost", "r.totalCost");

    /** Формат поля даты и времени в формах: его понимает input type="datetime-local". */
    private static final String DATE_TIME_FORMAT = "yyyy-MM-dd'T'HH:mm";

    /** Режимы общей страницы формы аренды: бронь клиента, оформление сотрудником, изменение брони. */
    private static final String MODE_BOOK = "book";
    private static final String MODE_CREATE = "create";
    private static final String MODE_EDIT = "edit";

    private final RentalService rentalService;
    private final InventoryService inventoryService;
    private final CustomerService customerService;
    private final UserService userService;

    /**
     * Создает контроллер страниц аренд.
     *
     * @param rentalService служба аренд: поиск, бронирование, выдача, прием и расчет стоимости
     * @param inventoryService служба инвентаря: список доступных единиц для формы аренды
     * @param customerService служба базы клиентов: карточки клиентов для формы выдачи
     * @param userService служба учетных записей: определяет роль и карточку клиента вошедшего пользователя
     */
    public RentalController(RentalService rentalService,
                            InventoryService inventoryService,
                            CustomerService customerService,
                            UserService userService) {
        this.rentalService = rentalService;
        this.inventoryService = inventoryService;
        this.customerService = customerService;
        this.userService = userService;
    }

    // ------------------------------------------------------------------ таблицы аренд

    /**
     * Все аренды для сотрудника и администратора. Необязательный параметр customer отбирает аренды одного клиента.
     *
     * @param customer идентификатор клиента, аренды которого нужно показать; без параметра выводятся все аренды
     * @param status статус аренды для фильтра; без параметра выводятся аренды с любым статусом
     * @param search текст поиска по ФИО клиента, названию и инвентарному номеру единицы; без параметра выводится все
     * @param sort ключ столбца сортировки, по умолчанию start; неизвестное значение заменяется столбцом даты начала
     * @param dir направление сортировки asc или desc, по умолчанию desc
     * @param page номер страницы, отсчитываемый с нуля
     * @param principal вошедший пользователь: таблица всех аренд открыта сотруднику и администратору
     * @param model модель, в которую добавляются страница аренд, фильтры и ссылки сортировки и переходов
     * @return имя шаблона rentals/list — таблица всех аренд
     */
    @GetMapping("/rentals")
    public String all(@RequestParam(required = false) Long customer,
                      @RequestParam(required = false) Rental.Status status,
                      @RequestParam(required = false) String search,
                      @RequestParam(defaultValue = "start") String sort,
                      @RequestParam(defaultValue = "desc") String dir,
                      @RequestParam(defaultValue = "0") int page,
                      Principal principal,
                      Model model) {
        return listPage(false, customer, status, search, sort, dir, page, principal.getName(), model);
    }

    /**
     * История своих аренд и карточка клиента.
     *
     * @param status статус аренды для фильтра; без параметра выводятся аренды с любым статусом
     * @param search текст поиска по названию и инвентарному номеру единицы; без параметра выводится все
     * @param sort ключ столбца сортировки, по умолчанию start; неизвестное значение заменяется столбцом даты начала
     * @param dir направление сортировки asc или desc, по умолчанию desc
     * @param page номер страницы, отсчитываемый с нуля
     * @param principal вошедший клиент, историю аренд которого нужно показать
     * @param model модель, в которую добавляются карточка клиента, его страница аренд, фильтры и ссылки сортировки и
     *          переходов
     * @return имя шаблона rentals/list — история собственных аренд клиента с его карточкой
     */
    @GetMapping("/rentals/my")
    public String mine(@RequestParam(required = false) Rental.Status status,
                       @RequestParam(required = false) String search,
                       @RequestParam(defaultValue = "start") String sort,
                       @RequestParam(defaultValue = "desc") String dir,
                       @RequestParam(defaultValue = "0") int page,
                       Principal principal,
                       Model model) {
        model.addAttribute("customer", userService.getCurrent(principal.getName()).getCustomer());
        return listPage(true, null, status, search, sort, dir, page, principal.getName(), model);
    }

    /**
     * Общая страница таблицы аренд для списка всех аренд и для истории клиента. Перед показом закрываются истекшие
     * брони, загружается страница аренд с платежами, а в модель добавляются фильтры, текущее время и ссылки
     * сортировки.
     *
     * @param own true для истории собственных аренд клиента, false для таблицы всех аренд
     * @param customerFilter идентификатор клиента — фильтр таблицы всех аренд; null означает всех клиентов
     * @param status статус аренды — фильтр; null означает любой статус
     * @param search строка поиска по клиенту и инвентарю; пустая строка или null означают, что фильтр не нужен
     * @param sort ключ столбца сортировки из адреса страницы
     * @param dir направление сортировки asc или desc
     * @param page номер страницы начиная с нуля
     * @param login логин вошедшего пользователя, по нему загружается история его аренд
     * @param model модель, в которую добавляются страница аренд, платежи, фильтры, текущее время и ссылки
     * @return имя шаблона rentals/list — таблица аренд
     */
    private String listPage(boolean own, Long customerFilter, Rental.Status status, String search, String sort,
                            String dir, int page, String login, Model model) {
        refreshStatuses();
        Pageable pageable = ListParams.pageable(page, sort, dir, "start", SORTS);
        Page<Rental> rentals = own
                ? rentalService.searchOwn(login, status, search, pageable)
                : rentalService.search(customerFilter, status, search, pageable);
        List<Long> ids = rentals.getContent().stream().map(Rental::getId).toList();
        model.addAttribute("rentals", rentals);
        model.addAttribute("payments", rentalService.paymentsOf(ids));
        model.addAttribute("own", own);
        model.addAttribute("statuses", Rental.Status.values());
        model.addAttribute("status", status);
        model.addAttribute("customerFilter", customerFilter);
        model.addAttribute("search", search);
        model.addAttribute("now", rentalService.currentTime());
        // карточка клиента: в истории клиента — его собственная, в общем списке — клиент из фильтра
        if (customerFilter != null) {
            model.addAttribute("customer", customerService.get(customerFilter));
        }
        model.addAttribute("links", new ListParams.TableLinks(own ? "/rentals/my" : "/rentals",
                ListParams.filters("search", search, "status", status, "customer", customerFilter),
                ListParams.sortKey(sort, "start", SORTS), ListParams.direction(dir)));
        return "rentals/list";
    }

    // ------------------------------------------------------------------ бронирование клиентом

    /**
     * Форма бронирования. В ней две кнопки: «Рассчитать стоимость» снова показывает страницу с расчетом,
     * «Забронировать» сохраняет бронь.
     *
     * @param form данные формы бронирования: единица инвентаря и срок; единицу можно передать параметром itemId из
     *          каталога
     * @param result результаты проверки полей формы; по ним определяется, задавать ли сроки по умолчанию и выводить
     *          ли расчет
     * @param principal вошедший клиент, от имени которого оформляется бронь
     * @param model модель, в которую добавляются расчет стоимости и данные страницы формы
     * @return имя шаблона rentals/form — страница бронирования с расчетом стоимости
     */
    @GetMapping("/rentals/book")
    public String bookForm(@ModelAttribute("form") RentalForm form,
                           BindingResult result,
                           Principal principal,
                           Model model) {
        refreshStatuses();
        setDefaults(form, false, result);
        showEstimate(form, result, model, principal.getName());
        return formPage(MODE_BOOK, principal, model);
    }

    /**
     * Сохраняет бронь клиента по форме, отправленной на {@code /rentals/book} (POST); адрес открыт только клиенту.
     * Параметр preview соответствует кнопке «Рассчитать стоимость»: тогда бронь не создается, а страница показывается
     * снова с расчетом. При ошибке заполнения, недопустимом сроке или занятой единице форма возвращается с
     * сообщением, после успешного бронирования открывается история своих аренд с сообщением, что бронь оформлена.
     *
     * @param form данные формы бронирования: единица инвентаря и срок аренды
     * @param result результаты проверки полей формы; в них добавляется отказ сервиса, если срок или занятость единицы
     *          не прошли
     * @param preview признак кнопки «Рассчитать стоимость»: не null означает показать расчет, не сохраняя бронь
     * @param principal вошедший клиент, от имени которого оформляется бронь
     * @param model модель, в которую добавляются расчет стоимости и данные страницы формы
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение об оформленной брони
     * @return имя шаблона rentals/form при расчете или ошибке, иначе перенаправление на {@code /rentals/my}
     */
    @PostMapping("/rentals/book")
    public String book(@Valid @ModelAttribute("form") RentalForm form,
                       BindingResult result,
                       @RequestParam(name = "preview", required = false) String preview,
                       Principal principal,
                       Model model,
                       RedirectAttributes redirectAttributes) {
        if (preview != null) {
            showEstimate(form, result, model, principal.getName());
            return formPage(MODE_BOOK, principal, model);
        }
        if (result.hasErrors()) {
            return formPage(MODE_BOOK, principal, model);
        }
        refreshStatuses();
        try {
            rentalService.book(form.getItemId(), form.getStart(), form.getEnd(), principal.getName());
        } catch (OperationNotAllowedException | ItemNotAvailableException ex) {
            result.reject("rental.refused", ex.getMessage());
            return formPage(MODE_BOOK, principal, model);
        }
        redirectAttributes.addFlashAttribute("success",
                "Бронь оформлена. Инвентарь нужно получить и оплатить у сотрудника пункта.");
        return afterSave(principal);
    }

    // ------------------------------------------------------------------ оформление выдачи сотрудником

    /**
     * Открывает форму выдачи по адресу {@code /rentals/new} (GET); страница доступна только сотруднику. Для формы
     * подбираются доступные единицы и клиенты, начало срока по умолчанию — текущее время, а срок — сутки.
     *
     * @param form данные формы аренды: клиент, единица инвентаря и срок; единицу можно передать параметром itemId из
     *          каталога
     * @param result результаты проверки полей формы; при первом открытии без ошибок задаются даты по умолчанию
     * @param principal вошедший сотрудник, для которого открывается форма
     * @param model модель, в которую добавляются доступные единицы, клиенты, расчет стоимости и лимиты бронирования
     * @return имя шаблона rentals/form — форма оформления аренды
     */
    @GetMapping("/rentals/new")
    public String createForm(@ModelAttribute("form") RentalForm form,
                             BindingResult result,
                             Principal principal,
                             Model model) {
        refreshStatuses();
        setDefaults(form, true, result);
        showEstimate(form, result, model, principal.getName());
        return formPage(MODE_CREATE, principal, model);
    }

    /**
     * Оформляет аренду по форме, отправленной на {@code /rentals} (POST); действие доступно только сотруднику. Если
     * начало не позже текущего времени, инвентарь сразу считается выданным и записывается платеж за аренду, иначе
     * создается бронь на будущее время; параметр preview показывает расчет без сохранения. При ошибке заполнения,
     * отсутствии клиента, недопустимом сроке или занятой единице форма возвращается с сообщением, после успеха
     * открывается таблица всех аренд с сообщением о результате.
     *
     * @param form данные формы аренды: клиент, единица инвентаря и срок
     * @param result результаты проверки полей формы; в них добавляется отказ, если не выбран клиент, а срок или
     *          занятость единицы не прошли
     * @param preview признак кнопки «Рассчитать стоимость»: не null означает показать расчет, не сохраняя аренду
     * @param principal вошедший сотрудник, который оформляет аренду
     * @param model модель, в которую добавляются расчет стоимости и данные страницы формы
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение о выдаче или о брони на будущее
     *          время
     * @return имя шаблона rentals/form при расчете или ошибке, иначе перенаправление на {@code /rentals}
     */
    @PostMapping("/rentals")
    public String create(@Valid @ModelAttribute("form") RentalForm form,
                         BindingResult result,
                         @RequestParam(name = "preview", required = false) String preview,
                         Principal principal,
                         Model model,
                         RedirectAttributes redirectAttributes) {
        if (preview != null) {
            showEstimate(form, result, model, principal.getName());
            return formPage(MODE_CREATE, principal, model);
        }
        if (result.hasErrors()) {
            return formPage(MODE_CREATE, principal, model);
        }
        if (form.getCustomerId() == null) {
            result.rejectValue("customerId", "rental.customer", "Выберите клиента");
            return formPage(MODE_CREATE, principal, model);
        }
        refreshStatuses();
        try {
            Rental rental = rentalService.create(form.getCustomerId(), form.getItemId(),
                    form.getStart(), form.getEnd(), principal.getName());
            String message = rental.getStatus() == Rental.Status.ACTIVE
                    ? "Инвентарь выдан, к оплате " + money(rental.getTotalCost()) + " ₽."
                    : "Бронь на будущее время оформлена.";
            redirectAttributes.addFlashAttribute("success", message);
        } catch (OperationNotAllowedException | ItemNotAvailableException ex) {
            result.reject("rental.refused", ex.getMessage());
            return formPage(MODE_CREATE, principal, model);
        }
        return "redirect:/rentals";
    }

    // ------------------------------------------------------------------ изменение и отмена брони

    /**
     * Открывает страницу изменения брони по адресу {@code /rentals/{id}/edit} (GET); страница доступна клиенту для
     * своей брони и сотруднику. В форму подставляются единица и срок брони и выводится расчет стоимости; выданную
     * аренду менять нельзя — страница выводит отказ текстом. Если аренды с таким номером нет, общий обработчик ошибок
     * показывает страницу 404.
     *
     * @param id идентификатор изменяемой брони из адреса
     * @param form данные формы брони: единица инвентаря и срок; пустые поля заполняются из брони
     * @param result результаты проверки полей формы; при ошибке поля формы не заменяются данными брони
     * @param principal вошедший пользователь: клиент видит только свою бронь, сотрудник — любую
     * @param model модель, в которую добавляются идентификатор брони, расчет стоимости и данные страницы формы
     * @return имя шаблона rentals/form — страница изменения брони
     */
    @GetMapping("/rentals/{id}/edit")
    public String editForm(@PathVariable Long id,
                           @ModelAttribute("form") RentalForm form,
                           BindingResult result,
                           Principal principal,
                           Model model) {
        refreshStatuses();
        Rental rental = rentalService.get(id, principal.getName());
        if (form.getItemId() == null && !result.hasErrors()) {
            form.setItemId(rental.getItem().getId());
            form.setStart(rental.getStartTime());
            form.setEnd(rental.getPlannedEnd());
        }
        return editPage(id, form, result, principal, model);
    }

    /**
     * Сохраняет измененные единицу или срок брони по форме, отправленной на {@code /rentals/{id}/edit} (POST);
     * действие доступно клиенту для своей брони и сотруднику. Параметр preview показывает расчет без сохранения. При
     * ошибке заполнения, отказе сервиса или занятой единице страница возвращается с сообщением, после успеха клиент
     * видит свои аренды, сотрудник — таблицу всех аренд, а сообщение «Изменения сохранены» выводится, только если
     * данные изменились.
     *
     * @param id идентификатор изменяемой брони из адреса
     * @param form данные формы брони: единица инвентаря и срок
     * @param result результаты проверки полей формы; в них добавляется отказ сервиса, если срок или занятость единицы
     *          не прошли
     * @param preview признак кнопки «Рассчитать стоимость»: не null означает показать расчет, не сохраняя изменения
     * @param principal вошедший пользователь: клиент меняет только свою бронь, сотрудник — любую
     * @param model модель, в которую добавляются расчет стоимости и данные страницы формы
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение о сохранении, если данные
     *          изменились
     * @return имя шаблона rentals/form при расчете или ошибке, иначе перенаправление на {@code /rentals/my} для
     *          клиента и на {@code /rentals} для сотрудника
     */
    @PostMapping("/rentals/{id}/edit")
    public String edit(@PathVariable Long id,
                       @Valid @ModelAttribute("form") RentalForm form,
                       BindingResult result,
                       @RequestParam(name = "preview", required = false) String preview,
                       Principal principal,
                       Model model,
                       RedirectAttributes redirectAttributes) {
        if (preview != null) {
            return editPage(id, form, result, principal, model);
        }
        if (result.hasErrors()) {
            return editPage(id, form, result, principal, model);
        }
        refreshStatuses();
        boolean changed;
        try {
            changed = rentalService.update(id, form.getItemId(), form.getStart(), form.getEnd(),
                    principal.getName());
        } catch (OperationNotAllowedException | ItemNotAvailableException ex) {
            result.reject("rental.refused", ex.getMessage());
            return editPage(id, form, result, principal, model);
        }
        // сообщение показывается, только если единица или срок действительно изменились
        if (changed) {
            redirectAttributes.addFlashAttribute("success", SAVED);
        }
        return afterSave(principal);
    }

    /**
     * Страница изменения брони с расчетом стоимости. Бронь для показа загружается после расчета:
     * если расчет закончился отказом, транзакция откатывается и загруженные раньше объекты
     * уже нельзя использовать в шаблоне. Выданную аренду менять нельзя: страница показывает
     * отказ текстом, а кнопка сохранения скрыта.
     *
     * @param id идентификатор брони из адреса
     * @param form данные формы брони: единица инвентаря и срок
     * @param result результаты проверки полей формы; в них добавляется отказ расчета, если срок или занятость не
     *          прошли
     * @param principal вошедший пользователь: клиент видит только свою бронь
     * @param model модель, в которую добавляются идентификатор брони, бронь, признак возможности изменения и расчет
     *          стоимости
     * @return имя шаблона rentals/form — страница изменения брони
     */
    private String editPage(Long id, RentalForm form, BindingResult result, Principal principal, Model model) {
        model.addAttribute("rentalId", id);
        showEstimate(form, result, model, principal.getName());
        Rental rental = rentalService.get(id, principal.getName());
        model.addAttribute("rental", rental);
        model.addAttribute("editable", rental.isEditable());
        return formPage(MODE_EDIT, principal, model);
    }

    /**
     * Отменяет бронь по запросу на {@code /rentals/{id}/delete} (POST); действие доступно клиенту для своей брони и
     * сотруднику. Отменить можно только бронь, в том числе истекшую: для выданной или возвращенной аренды открывается
     * список аренд с сообщением об отказе, после отмены — с сообщением «Бронь отменена».
     *
     * @param id идентификатор отменяемой брони из адреса
     * @param principal вошедший пользователь: клиент отменяет только свою бронь, сотрудник — любую
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение об отмене брони или об отказе
     * @return перенаправление на {@code /rentals/my} для клиента и на {@code /rentals} для сотрудника
     */
    @PostMapping("/rentals/{id}/delete")
    public String delete(@PathVariable Long id,
                         Principal principal,
                         RedirectAttributes redirectAttributes) {
        try {
            rentalService.delete(id, principal.getName());
            redirectAttributes.addFlashAttribute("success", "Бронь отменена");
        } catch (OperationNotAllowedException ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
        }
        return afterSave(principal);
    }

    // ------------------------------------------------------------------ выдача и прием

    /**
     * Выдача забронированного инвентаря кнопкой в таблице аренд.
     *
     * @param id идентификатор брони из адреса, по которой выдается инвентарь
     * @param principal вошедший сотрудник, который выдает инвентарь
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение о выдаче с суммой к оплате или
     *          об отказе
     * @return перенаправление на {@code /rentals} — таблицу всех аренд с сообщением о выдаче или об отказе
     */
    @PostMapping("/rentals/{id}/issue")
    public String issue(@PathVariable Long id,
                        Principal principal,
                        RedirectAttributes redirectAttributes) {
        refreshStatuses();
        try {
            Rental rental = rentalService.issue(id, principal.getName());
            redirectAttributes.addFlashAttribute("success",
                    "Инвентарь выдан, к оплате " + money(rental.getTotalCost()) + " ₽.");
        } catch (OperationNotAllowedException | ItemNotAvailableException ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/rentals";
    }

    /**
     * Страница приема: время возврата, состояние инвентаря, штраф за повреждение.
     *
     * @param id идентификатор аренды из адреса, по которой принимается инвентарь
     * @param principal вошедший сотрудник, который принимает инвентарь
     * @param model модель, в которую добавляются аренда, форма приема с текущим временем и сумма за просрочку на это
     *          время
     * @return имя шаблона rentals/return — страница приема инвентаря
     */
    @GetMapping("/rentals/{id}/return")
    public String returnForm(@PathVariable Long id, Principal principal, Model model) {
        Rental rental = rentalService.getActive(id);
        ReturnForm form = new ReturnForm(rental.getItem().getCondition());
        form.setActualEnd(rentalService.currentTime());
        model.addAttribute("rental", rental);
        model.addAttribute("form", form);
        model.addAttribute("lateFee", rentalService.lateFeeAt(rental, form.getActualEnd()));
        return returnPage(model);
    }

    /**
     * Прием инвентаря. Кнопка «Рассчитать штраф» снова показывает страницу с расчетом для указанного времени,
     * «Принять инвентарь» сохраняет возврат.
     *
     * @param id идентификатор аренды из адреса, по которой принимается инвентарь
     * @param form данные формы приема: время возврата, состояние и статус инвентаря, штраф за повреждение
     * @param result результаты проверки полей формы
     * @param preview признак кнопки «Рассчитать штраф»: не null означает показать расчет, не сохраняя возврат
     * @param principal вошедший сотрудник, который принимает инвентарь
     * @param model модель, в которую добавляются аренда и расчет штрафа за просрочку
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение о приеме инвентаря с итоговой
     *          суммой
     * @return имя шаблона rentals/return при расчете штрафа или ошибке, иначе перенаправление на {@code /rentals} —
     *          таблицу всех аренд
     */
    @PostMapping("/rentals/{id}/return")
    public String returnItem(@PathVariable Long id,
                             @Valid @ModelAttribute("form") ReturnForm form,
                             BindingResult result,
                             @RequestParam(name = "preview", required = false) String preview,
                             Principal principal,
                             Model model,
                             RedirectAttributes redirectAttributes) {
        Rental rental = rentalService.getActive(id);
        LocalDateTime actualEnd = form.getActualEnd() == null ? rentalService.currentTime() : form.getActualEnd();
        BigDecimal lateFee = rentalService.lateFeeAt(rental, actualEnd);
        model.addAttribute("lateFee", lateFee);
        if (preview != null || result.hasErrors()) {
            model.addAttribute("rental", rental);
            return returnPage(model);
        }
        try {
            rentalService.returnItem(id, actualEnd, form.getCondition(), form.getStatus(), form.getDamageFee());
        } catch (OperationNotAllowedException ex) {
            model.addAttribute("error", ex.getMessage());
            // После отказа транзакция откатывается, поэтому аренда для показа загружается заново.
            model.addAttribute("rental", rentalService.getActive(id));
            return returnPage(model);
        }
        StringBuilder message = new StringBuilder("Инвентарь принят, статус: ")
                .append(form.getStatus().getLabel()).append('.');
        if (lateFee.signum() > 0) {
            message.append(" Штраф за просрочку: ").append(money(lateFee)).append(" ₽.");
        }
        if (form.getDamageFee() != null && form.getDamageFee().signum() > 0) {
            message.append(" Штраф за повреждение: ").append(money(form.getDamageFee())).append(" ₽.");
        }
        redirectAttributes.addFlashAttribute("success", message.toString());
        // после приема открывается полная таблица аренд, без фильтра по статусу
        return "redirect:/rentals";
    }

    /**
     * Заполняет страницу приема инвентаря общими данными: списки состояний и статусов единицы и коэффициент
     * просрочки.
     *
     * @param model модель, в которую добавляются списки состояний и статусов единицы и коэффициент просрочки K
     * @return имя шаблона rentals/return — страница приема инвентаря
     */
    private String returnPage(Model model) {
        model.addAttribute("conditions", Condition.values());
        model.addAttribute("itemStatuses", Status.values());
        model.addAttribute("lateFeeFactor", rentalService.lateFeeFactor());
        return "rentals/return";
    }

    // ------------------------------------------------------------------ вспомогательные методы

    /** Закрывает брони, срок которых уже прошел, отдельной транзакцией до основной операции. */
    private void refreshStatuses() {
        rentalService.expireOverdue();
    }

    /**
     * Общие данные страницы формы: доступный инвентарь, отметки о занятости, клиенты для сотрудника,
     * лимиты бронирования.
     *
     * @param mode режим страницы: book для бронирования клиентом, create для оформления сотрудником, edit для
     *          изменения брони
     * @param principal вошедший пользователь: по его роли решается, показать ли список клиентов или число открытых
     *          броней
     * @param model модель, в которую добавляются данные страницы формы
     * @return имя шаблона rentals/form — общая страница формы аренды
     */
    private String formPage(String mode, Principal principal, Model model) {
        List<InventoryItem> items = inventoryService.availableItems();
        boolean client = userService.getCurrent(principal.getName()).hasRole(Role.CLIENT);
        Rental rental = (Rental) model.getAttribute("rental");
        if (rental != null && items.stream().noneMatch(item -> item.getId().equals(rental.getItem().getId()))) {
            // Единица брони выбыла из списка доступных (например, ушла в ремонт). Она остается в списке
            // выбора, иначе браузер подставит первую строку и бронь молча переедет на другой инвентарь.
            model.addAttribute("extraItem", rental.getItem());
        }
        model.addAttribute("mode", mode);
        model.addAttribute("items", items);
        model.addAttribute("client", client);
        model.addAttribute("busyNotes",
                rentalService.busyNotes(items.stream().map(InventoryItem::getId).toList()));
        model.addAttribute("maxOpenBookings", rentalService.maxOpenBookings());
        model.addAttribute("bookingHorizon", rentalService.bookingHorizon());
        model.addAttribute("bookingHorizonMonths", rentalService.bookingHorizonMonths());
        model.addAttribute("now", rentalService.currentTime());
        if (client) {
            Customer customer = userService.getCurrent(principal.getName()).getCustomer();
            model.addAttribute("openBookings", rentalService.openBookings(customer == null ? null : customer.getId()));
        } else {
            model.addAttribute("customers", customerService.all());
        }
        return "rentals/form";
    }

    /**
     * После сохранения клиент возвращается к своим арендам, сотрудник — к таблице всех аренд.
     *
     * @param principal вошедший пользователь, по его роли выбирается адрес возврата
     * @return перенаправление на {@code /rentals/my} для клиента и на {@code /rentals} для остальных ролей
     */
    private String afterSave(Principal principal) {
        boolean client = userService.getCurrent(principal.getName()).hasRole(Role.CLIENT);
        return client ? "redirect:/rentals/my" : "redirect:/rentals";
    }

    /**
     * Первое открытие формы: начало сейчас для сотрудника, через час для клиента, срок — сутки.
     *
     * @param form форма аренды, в которую записываются даты по умолчанию
     * @param staff true, если форму открыл сотрудник, false, если клиент
     * @param result результаты проверки полей формы: при ошибке даты не меняются
     */
    private void setDefaults(RentalForm form, boolean staff, BindingResult result) {
        if (result.hasErrors()) {
            return;
        }
        if (form.getStart() == null) {
            LocalDateTime start = rentalService.currentTime();
            form.setStart(staff ? start : start.plusHours(1).withMinute(0));
        }
        if (form.getEnd() == null) {
            form.setEnd(form.getStart().plusDays(1));
        }
    }

    /**
     * Предварительный расчет, когда в форме уже выбран инвентарь и заполнены обе даты.
     *
     * @param form форма с выбранной единицей инвентаря и сроком аренды
     * @param result результаты проверки полей формы; в них добавляется отказ, если срок или занятость не прошли
     * @param model модель: из нее берется идентификатор изменяемой брони, в нее добавляется расчет стоимости
     * @param login логин пользователя, от имени которого считается стоимость
     */
    private void showEstimate(RentalForm form, BindingResult result, Model model, String login) {
        if (result.hasErrors() || form.getItemId() == null || form.getStart() == null || form.getEnd() == null) {
            return;
        }
        // при изменении брони она сама не считается помехой собственному новому сроку
        Long rentalId = (Long) model.getAttribute("rentalId");
        try {
            Estimate estimate = rentalService.preview(form.getItemId(), form.getStart(), form.getEnd(), rentalId, login);
            model.addAttribute("estimate", estimate);
        } catch (OperationNotAllowedException | ItemNotAvailableException ex) {
            result.reject("rental.refused", ex.getMessage());
        }
    }

    /**
     * Сумма в русском формате: 2 250,00.
     *
     * @param value сумма, которую форматируют
     * @return сумма строкой с двумя знаками после запятой и разбиением на разряды
     */
    private static String money(BigDecimal value) {
        return String.format(Locale.forLanguageTag("ru"), "%,.2f", value);
    }

    // ------------------------------------------------------------------ формы

    /** Данные формы бронирования и оформления аренды. */
    public static class RentalForm {

        private Long customerId;

        @NotNull(message = "Выберите инвентарь")
        private Long itemId;

        @NotNull(message = "Введите дату и время начала")
        @DateTimeFormat(pattern = DATE_TIME_FORMAT)
        private LocalDateTime start;

        @NotNull(message = "Введите дату и время окончания")
        @DateTimeFormat(pattern = DATE_TIME_FORMAT)
        private LocalDateTime end;

        /** Создает пустую форму аренды: клиент, единица инвентаря и срок не заданы. */
        public RentalForm() {
        }

        /**
         * Возвращает идентификатор клиента, для которого сотрудник оформляет аренду.
         *
         * @return идентификатор клиента — обязателен при оформлении сотрудником, при бронировании клиентом не
         *          используется
         */
        public Long getCustomerId() {
            return customerId;
        }

        /**
         * Задает идентификатор клиента, для которого сотрудник оформляет аренду.
         *
         * @param customerId идентификатор клиента из списка выбора или null, если клиент не выбран
         */
        public void setCustomerId(Long customerId) {
            this.customerId = customerId;
        }

        /**
         * Возвращает идентификатор выбранной единицы инвентаря.
         *
         * @return идентификатор единицы инвентаря — обязательное поле
         */
        public Long getItemId() {
            return itemId;
        }

        /**
         * Задает идентификатор выбранной единицы инвентаря.
         *
         * @param itemId идентификатор единицы инвентаря — обязательное поле
         */
        public void setItemId(Long itemId) {
            this.itemId = itemId;
        }

        /**
         * Возвращает дату и время начала аренды из формы.
         *
         * @return дата и время начала аренды с точностью до минуты — обязательное поле
         */
        public LocalDateTime getStart() {
            return start;
        }

        /**
         * Задает дату и время начала аренды в форме.
         *
         * @param start дата и время начала аренды с точностью до минуты — обязательное поле
         */
        public void setStart(LocalDateTime start) {
            this.start = start;
        }

        /**
         * Возвращает дату и время окончания аренды из формы.
         *
         * @return дата и время окончания аренды с точностью до минуты — обязательное поле, должно быть позже начала
         */
        public LocalDateTime getEnd() {
            return end;
        }

        /**
         * Задает дату и время окончания аренды в форме.
         *
         * @param end дата и время окончания аренды с точностью до минуты — обязательное поле, должно быть позже
         *          начала
         */
        public void setEnd(LocalDateTime end) {
            this.end = end;
        }

    }

    /** Данные формы приема инвентаря. */
    public static class ReturnForm {

        @NotNull(message = "Введите дату и время возврата")
        @DateTimeFormat(pattern = DATE_TIME_FORMAT)
        private LocalDateTime actualEnd;

        @NotNull(message = "Выберите состояние инвентаря")
        private Condition condition;

        @NotNull(message = "Выберите статус единицы после возврата")
        private Status status = Status.AVAILABLE;

        @DecimalMin(value = "0", message = "Штраф не может быть отрицательным")
        @Digits(integer = 8, fraction = 2, message = "Не более 8 цифр до запятой и двух после")
        private BigDecimal damageFee = BigDecimal.ZERO;

        /**
         * Создает форму приема по умолчанию: статус единицы после возврата «Доступна», штраф за повреждение равен
         * нулю; время возврата и состояние инвентаря задаются позже.
         */
        public ReturnForm() {
        }

        /**
         * Создает форму приема с состоянием инвентаря, которое зафиксировано у единицы до возврата.
         *
         * @param condition текущее состояние единицы инвентаря, которое подставляется в форму
         */
        public ReturnForm(Condition condition) {
            this.condition = condition;
        }

        /**
         * Возвращает фактическое время возврата инвентаря.
         *
         * @return дата и время возврата с точностью до минуты — обязательное поле
         */
        public LocalDateTime getActualEnd() {
            return actualEnd;
        }

        /**
         * Задает фактическое время возврата инвентаря.
         *
         * @param actualEnd дата и время возврата с точностью до минуты — обязательное поле
         */
        public void setActualEnd(LocalDateTime actualEnd) {
            this.actualEnd = actualEnd;
        }

        /**
         * Возвращает состояние инвентаря после возврата из формы.
         *
         * @return состояние инвентаря после возврата — обязательный выбор: новое, хорошее, изношенное или требует
         *          ремонта
         */
        public Condition getCondition() {
            return condition;
        }

        /**
         * Задает состояние инвентаря после возврата в форме.
         *
         * @param condition состояние инвентаря после возврата — обязательный выбор: новое, хорошее, изношенное или
         *          требует ремонта
         */
        public void setCondition(Condition condition) {
            this.condition = condition;
        }

        /**
         * Возвращает статус единицы после возврата из формы; по умолчанию «Доступна».
         *
         * @return статус единицы после возврата: доступна, в ремонте или списана
         */
        public Status getStatus() {
            return status;
        }

        /**
         * Задает статус единицы после возврата в форме.
         *
         * @param status статус единицы после возврата: доступна, в ремонте или списана
         */
        public void setStatus(Status status) {
            this.status = status;
        }

        /**
         * Возвращает штраф за повреждение из формы; ноль означает, что штрафа нет.
         *
         * @return штраф за повреждение — число не меньше нуля, не более 8 цифр до запятой и двух после
         */
        public BigDecimal getDamageFee() {
            return damageFee;
        }

        /**
         * Задает штраф за повреждение в форме.
         *
         * @param damageFee штраф за повреждение — число не меньше нуля, не более 8 цифр до запятой и двух после
         */
        public void setDamageFee(BigDecimal damageFee) {
            this.damageFee = damageFee;
        }

    }

}
