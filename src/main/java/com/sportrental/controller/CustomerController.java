package com.sportrental.controller;

import com.sportrental.exception.OperationNotAllowedException;
import com.sportrental.model.Customer;
import com.sportrental.service.CustomerService;
import com.sportrental.service.ListParams;
import com.sportrental.validation.LettersOnly;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Map;

/**
 * Страницы базы клиентов: таблица с поиском и сортировкой, добавление, правка и удаление.
 * Доступны только сотруднику.
 */
@Controller
public class CustomerController {

    /** Сообщение после любого изменения данных: одно и то же на всех страницах системы. */
    private static final String SAVED = "Изменения сохранены";

    /** Разрешенные столбцы сортировки: ключ из адреса и путь в запросе JPQL. */
    private static final Map<String, String> SORTS = Map.of(
            "name", "c.fullName",
            "phone", "c.phone",
            "email", "c.email");

    private final CustomerService customerService;

    /**
     * Создает контроллер страниц базы клиентов.
     *
     * @param customerService служба базы клиентов: поиск, сохранение, удаление и восстановление карточек
     */
    public CustomerController(CustomerService customerService) {
        this.customerService = customerService;
    }

    /**
     * Открывает таблицу клиентов по адресу {@code /customers} (GET); страница доступна только сотруднику. Список
     * можно искать по ФИО, телефону или почте, сортировать по этим столбцам и листать по 10 записей; удаленные
     * карточки остаются в таблице с пометкой «(удален)».
     *
     * @param search текст поиска по ФИО, телефону и почте; без параметра выводятся все клиенты
     * @param sort ключ столбца сортировки (name, phone или email); неизвестное значение заменяется столбцом ФИО
     * @param dir направление сортировки asc или desc, по умолчанию asc
     * @param page номер страницы, отсчитываемый с нуля
     * @param model модель, в которую добавляются страница клиентов, текст поиска и ссылки сортировки и переходов
     * @return имя шаблона customers/list — таблица клиентов
     */
    @GetMapping("/customers")
    public String list(@RequestParam(required = false) String search,
                       @RequestParam(defaultValue = "name") String sort,
                       @RequestParam(defaultValue = "asc") String dir,
                       @RequestParam(defaultValue = "0") int page,
                       Model model) {
        Page<Customer> customers = customerService.search(search,
                ListParams.pageable(page, sort, dir, "name", SORTS));
        model.addAttribute("customers", customers);
        model.addAttribute("search", search);
        model.addAttribute("links", new ListParams.TableLinks("/customers", ListParams.filters("search", search),
                ListParams.sortKey(sort, "name", SORTS), ListParams.direction(dir)));
        return "customers/list";
    }

    /**
     * Открывает пустую форму нового клиента по адресу {@code /customers/new} (GET); страница доступна только
     * сотруднику. Для добавления и правки клиента используется один и тот же шаблон.
     *
     * @param model модель, в которую добавляется пустая форма с именем form
     * @return имя шаблона customers/form — форма клиента
     */
    @GetMapping("/customers/new")
    public String createForm(Model model) {
        model.addAttribute("form", new CustomerForm());
        return "customers/form";
    }

    /**
     * Сохраняет нового клиента по данным формы, отправленной на {@code /customers/new} (POST); действие доступно
     * только сотруднику. Если форма заполнена с ошибками, она показывается снова с сообщениями под полями. После
     * сохранения открывается таблица клиентов с сообщением «Клиент добавлен».
     *
     * @param form данные формы клиента: ФИО, телефон и почта
     * @param result результаты проверки полей формы
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение о добавлении клиента
     * @return имя шаблона customers/form при ошибке заполнения, иначе перенаправление на {@code /customers}
     */
    @PostMapping("/customers/new")
    public String create(@Valid @ModelAttribute("form") CustomerForm form,
                         BindingResult result,
                         RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) {
            return "customers/form";
        }
        customerService.save(null, form.getFullName(), form.getPhone(), form.getEmail());
        redirectAttributes.addFlashAttribute("success", "Клиент добавлен");
        return "redirect:/customers";
    }

    /**
     * Открывает форму с данными клиента по адресу {@code /customers/{id}/edit} (GET); страница доступна только
     * сотруднику. Если клиента с таким номером нет, исключение передает запрос общему обработчику ошибок, и
     * пользователь видит страницу 404.
     *
     * @param id идентификатор клиента из адреса
     * @param model модель, в которую добавляются форма с данными клиента и идентификатор клиента
     * @return имя шаблона customers/form — форма клиента
     */
    @GetMapping("/customers/{id}/edit")
    public String editForm(@PathVariable Long id, Model model) {
        Customer customer = customerService.get(id);
        CustomerForm form = new CustomerForm();
        form.setFullName(customer.getFullName());
        form.setPhone(customer.getPhone());
        form.setEmail(customer.getEmail());
        model.addAttribute("form", form);
        model.addAttribute("customerId", id);
        return "customers/form";
    }

    /**
     * Сохраняет измененные данные клиента по форме, отправленной на {@code /customers/{id}/edit} (POST); действие
     * доступно только сотруднику. При ошибке заполнения форма показывается снова с сообщениями под полями. После
     * сохранения открывается таблица клиентов, а сообщение «Изменения сохранены» выводится, только если хотя бы одно
     * поле изменилось.
     *
     * @param id идентификатор изменяемого клиента из адреса
     * @param form данные формы клиента: ФИО, телефон и почта
     * @param result результаты проверки полей формы
     * @param model модель; в нее добавляется идентификатор клиента, если форма показывается снова
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение о сохранении, если данные
     *          изменились
     * @return имя шаблона customers/form при ошибке заполнения, иначе перенаправление на {@code /customers}
     */
    @PostMapping("/customers/{id}/edit")
    public String edit(@PathVariable Long id,
                       @Valid @ModelAttribute("form") CustomerForm form,
                       BindingResult result,
                       Model model,
                       RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) {
            model.addAttribute("customerId", id);
            return "customers/form";
        }
        // сообщение показывается, только если хотя бы одно поле действительно изменилось
        if (customerService.save(id, form.getFullName(), form.getPhone(), form.getEmail())) {
            redirectAttributes.addFlashAttribute("success", SAVED);
        }
        return "redirect:/customers";
    }

    /**
     * Удаление карточки клиента: пометка «(удалён)», завершенные аренды остаются в истории.
     *
     * @param id идентификатор удаляемого клиента из адреса {@code /customers/{id}/delete}
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение о результате удаления
     * @return перенаправление на {@code /customers} — таблицу клиентов
     */
    @PostMapping("/customers/{id}/delete")
    public String delete(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            boolean accountBlocked = customerService.delete(id);
            redirectAttributes.addFlashAttribute("success", "Клиент удален, его завершенные аренды сохранены в истории"
                    + (accountBlocked ? ". Учетная запись клиента заблокирована" : ""));
        } catch (OperationNotAllowedException ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/customers";
    }

    /**
     * Возврат удаленной карточки клиента: вместе с ней включается его учетная запись.
     *
     * @param id идентификатор восстанавливаемого клиента из адреса {@code /customers/{id}/restore}
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение о восстановлении карточки
     * @return перенаправление на {@code /customers} — таблицу клиентов
     */
    @PostMapping("/customers/{id}/restore")
    public String restore(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        customerService.restore(id);
        redirectAttributes.addFlashAttribute("success", "Карточка клиента восстановлена, учетная запись снова доступна");
        return "redirect:/customers";
    }

    /** Данные формы клиента. */
    public static class CustomerForm {

        @NotBlank(message = "Введите фамилию, имя и отчество")
        @Size(max = 100, message = "ФИО не длиннее 100 символов")
        @LettersOnly(message = "В ФИО можно вводить только буквы, пробелы и дефис")
        private String fullName = "";

        @NotBlank(message = "Введите телефон")
        @Pattern(regexp = "\\+?[0-9\\s\\-()]{5,20}",
                message = "Телефон из цифр, может начинаться со знака +, например +7 900 123-45-67")
        private String phone = "";

        @Email(message = "Неверный адрес электронной почты")
        @Size(max = 100, message = "Адрес почты не длиннее 100 символов")
        private String email = "";

        /** Создает пустую форму клиента: все текстовые поля равны пустой строке. */
        public CustomerForm() {
        }

        /**
         * Возвращает ФИО клиента из формы.
         *
         * @return фамилия, имя и отчество — обязательное поле из букв, пробелов и дефисов не длиннее 100 символов
         */
        public String getFullName() {
            return fullName;
        }

        /**
         * Задает ФИО клиента в форме.
         *
         * @param fullName фамилия, имя и отчество — обязательное поле из букв, пробелов и дефисов не длиннее 100
         *          символов
         */
        public void setFullName(String fullName) {
            this.fullName = fullName;
        }

        /**
         * Возвращает телефон клиента из формы.
         *
         * @return телефон — обязательное поле из 5–20 цифр, пробелов, дефисов и скобок, может начинаться со знака
         *          плюс
         */
        public String getPhone() {
            return phone;
        }

        /**
         * Задает телефон клиента в форме.
         *
         * @param phone телефон — обязательное поле из 5–20 цифр, пробелов, дефисов и скобок, может начинаться со
         *          знака плюс
         */
        public void setPhone(String phone) {
            this.phone = phone;
        }

        /**
         * Возвращает адрес электронной почты клиента из формы.
         *
         * @return адрес электронной почты — необязательное поле правильного формата не длиннее 100 символов; пустая
         *          строка, если почта не заполнена
         */
        public String getEmail() {
            return email;
        }

        /**
         * Задает адрес электронной почты клиента в форме.
         *
         * @param email адрес электронной почты — необязательное поле правильного формата не длиннее 100 символов
         */
        public void setEmail(String email) {
            this.email = email;
        }

    }

}
