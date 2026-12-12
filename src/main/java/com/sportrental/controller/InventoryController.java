package com.sportrental.controller;

import com.sportrental.exception.OperationNotAllowedException;
import com.sportrental.model.InventoryItem;
import com.sportrental.model.ItemPhoto;
import com.sportrental.model.Tariff;
import com.sportrental.model.User;
import com.sportrental.service.InventoryService;
import com.sportrental.service.InventoryService.Saved;
import com.sportrental.service.ListParams;
import com.sportrental.service.PhotoService;
import com.sportrental.service.RentalService;
import com.sportrental.service.UserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Page;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.DigestUtils;
import org.springframework.util.MultiValueMap;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Каталог инвентаря для всех ролей и управление каталогом, категориями и тарифами
 * для сотрудника. Контроллер принимает параметры поиска и сортировки, вызывает сервис
 * и выбирает шаблон для ответа. Каталог показывается плитками или таблицей: вид выбирает
 * пользователь, по умолчанию клиенту показываются плитки, сотруднику и администратору — таблица.
 */
@Controller
public class InventoryController {

    /** Сообщение после любого изменения данных: одно и то же на всех страницах системы. */
    private static final String SAVED = "Изменения сохранены";

    /** Разрешенные столбцы сортировки каталога: ключ из адреса и путь в запросе JPQL. */
    private static final Map<String, String> SORTS = Map.of(
            "name", "i.name",
            "number", "i.inventoryNumber",
            "category", "c.name",
            "size", "i.size",
            "price", "t.pricePerDay",
            "hour", "t.pricePerHour",
            "condition", "i.condition",
            "status", "i.status");

    private final InventoryService inventoryService;
    private final RentalService rentalService;
    private final PhotoService photoService;
    private final UserService userService;

    /**
     * Создает контроллер каталога инвентаря, категорий и тарифов.
     *
     * @param inventoryService служба инвентаря: поиск, сохранение и удаление единиц, категории и тарифы
     * @param rentalService служба аренд: составляет отметки о занятости единиц для каталога
     * @param photoService служба фото инвентаря: подбирает фото для плиток каталога
     * @param userService служба учетных записей: определяет выбранный пользователем вид каталога
     */
    public InventoryController(InventoryService inventoryService,
                               RentalService rentalService,
                               PhotoService photoService,
                               UserService userService) {
        this.inventoryService = inventoryService;
        this.rentalService = rentalService;
        this.photoService = photoService;
        this.userService = userService;
    }

    // ------------------------------------------------------------------ каталог

    /**
     * Каталог: главная страница системы. Список открывается по 10 записей, кнопка «Показать ещё»
     * и прокрутка до конца дописывают следующие 10 к уже показанным: параметр count задает,
     * сколько записей вывести.
     *
     * @param search текст поиска по названию, инвентарному номеру и размеру единицы; без параметра выводится весь
     *          каталог
     * @param category идентификатор категории для фильтра; без параметра выводятся единицы всех категорий
     * @param condition физическое состояние для фильтра; без параметра выводятся единицы в любом состоянии
     * @param status статус для фильтра; без параметра выводятся единицы с любым статусом
     * @param sort ключ столбца сортировки, по умолчанию name; неизвестное значение заменяется названием
     * @param dir направление сортировки asc или desc, по умолчанию asc
     * @param count число записей на странице; без него выводится страница стандартного размера, а кнопка «Показать
     *          еще» увеличивает число
     * @param principal вошедший пользователь, за которым закреплен выбранный вид каталога
     * @param model модель, в которую добавляются записи каталога, фото, отметки о занятости единиц и параметры
     *          страницы
     * @return имя шаблона inventory/list — каталог в выбранном пользователем виде, плитками или таблицей
     */
    @GetMapping({"/", "/inventory"})
    public String list(@RequestParam(required = false) String search,
                       @RequestParam(required = false) Long category,
                       @RequestParam(required = false) InventoryItem.Condition condition,
                       @RequestParam(required = false) InventoryItem.Status status,
                       @RequestParam(defaultValue = "name") String sort,
                       @RequestParam(defaultValue = "asc") String dir,
                       @RequestParam(name = "count", required = false) Integer count,
                       Principal principal,
                       Model model) {
        int size = ListParams.pageSize(count == null ? ListParams.PAGE_SIZE : count);
        Page<InventoryItem> items = inventoryService.search(search, category, condition, status,
                ListParams.pageable(0, size, sort, dir, "name", SORTS));
        List<Long> ids = items.getContent().stream().map(InventoryItem::getId).toList();
        model.addAttribute("view", User.VIEW_TILES.equals(userService.catalogView(principal.getName()))
                ? User.VIEW_TILES : User.VIEW_TABLE);
        model.addAttribute("categories", inventoryService.categories());
        model.addAttribute("conditions", InventoryItem.Condition.values());
        model.addAttribute("statuses", InventoryItem.Status.values());
        model.addAttribute("items", items);
        model.addAttribute("photoIds", photoService.photoIds(ids));
        model.addAttribute("busyNotes", rentalService.busyNotes(ids));
        model.addAttribute("search", search);
        model.addAttribute("category", category);
        model.addAttribute("condition", condition);
        model.addAttribute("status", status);
        String currentSort = ListParams.sortKey(sort, "name", SORTS);
        String direction = ListParams.direction(dir);
        // фильтры и сортировка повторяются в ссылках таблицы и «Показать ещё», поэтому в них
        // сохраняется и count — раскрытый список не сворачивается при смене сортировки
        Map<String, Object> filters = ListParams.filters("search", search, "category", category,
                "condition", condition, "status", status, "count", count);
        // ссылка «Показать ещё»: те же фильтры и сортировка, но на 10 записей больше
        boolean hasMore = items.getTotalElements() > items.getNumberOfElements();
        model.addAttribute("hasMore", hasMore);
        model.addAttribute("moreLink", hasMore
                ? ListParams.url("/inventory", ListParams.filters("count", size + ListParams.PAGE_SIZE,
                        "search", search, "category", category, "condition", condition, "status", status,
                        "sort", currentSort, "dir", direction))
                : null);
        // ссылки переключения вида: те же фильтры, список открывается с начала
        Map<String, Object> viewFilters = ListParams.filters("search", search, "category", category,
                "condition", condition, "status", status, "sort", currentSort, "dir", direction);
        model.addAttribute("tilesLink", ListParams.url("/inventory/view/" + User.VIEW_TILES, viewFilters));
        model.addAttribute("tableLink", ListParams.url("/inventory/view/" + User.VIEW_TABLE, viewFilters));
        model.addAttribute("links", new ListParams.TableLinks("/inventory", filters, currentSort, direction));
        return "inventory/list";
    }

    /**
     * Переключение вида каталога: плитки или таблица. Выбор запоминается за пользователем.
     *
     * @param mode вид каталога из адреса страницы: плитки или таблица
     * @param params все параметры запроса текущей страницы (поиск, фильтры, сортировка), которые переносятся в новый
     *          адрес
     * @param principal вошедший пользователь, за которым закрепляется выбранный вид каталога
     * @return перенаправление на {@code /inventory} с прежними параметрами поиска и сортировки
     */
    @GetMapping("/inventory/view/{mode}")
    public String view(@PathVariable String mode,
                       @RequestParam MultiValueMap<String, String> params,
                       Principal principal) {
        userService.setCatalogView(principal.getName(), mode);
        return "redirect:" + ListParams.url("/inventory", params.toSingleValueMap());
    }

    /**
     * Фотография единицы для плиток каталога. Ответ кэшируется браузером и проверяется по ETag.
     *
     * @param id идентификатор единицы инвентаря из адреса
     * @param ifNoneMatch значение заголовка If-None-Match с ETag, полученным браузером раньше; при совпадении фото не
     *          передается
     * @return ответ с фото инвентаря и заголовком ETag; 304 без тела, если присланный браузером ETag совпадает, или
     *          404, если у единицы нет фото
     */
    @GetMapping("/inventory/{id}/photo")
    public ResponseEntity<byte[]> photo(@PathVariable Long id,
                                        @RequestHeader(name = "If-None-Match", required = false) String ifNoneMatch) {
        Optional<ItemPhoto> photo = photoService.get(id);
        if (photo.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        byte[] data = photo.get().getData();
        String etag = "\"" + DigestUtils.md5DigestAsHex(data) + "\"";
        CacheControl cache = CacheControl.noCache().mustRevalidate();
        if (etag.equals(ifNoneMatch)) {
            return ResponseEntity.status(304).eTag(etag).cacheControl(cache).build();
        }
        return ResponseEntity.ok().eTag(etag).cacheControl(cache)
                .contentType(MediaType.parseMediaType(photo.get().getContentType()))
                .body(data);
    }

    // ------------------------------------------------------------------ единицы инвентаря

    /**
     * Открывает пустую форму новой единицы инвентаря по адресу {@code /inventory/new} (GET); страница доступна только
     * сотруднику. Для добавления и правки единицы используется один и тот же шаблон.
     *
     * @param model модель, в которую добавляются пустая форма с именем form, списки категорий, состояний и статусов
     * @return имя шаблона inventory/form — форма единицы инвентаря
     */
    @GetMapping("/inventory/new")
    public String createForm(Model model) {
        model.addAttribute("form", new ItemForm());
        return formPage(model);
    }

    /**
     * Добавление единицы. Вместе с данными можно сразу загрузить фото для плиточного вида.
     *
     * @param form данные формы единицы инвентаря: инвентарный номер, название, категория, размер, состояние и статус
     * @param result результаты проверки полей формы; в них добавляется ошибка занятого инвентарного номера
     * @param photo загруженный файл фото инвентаря для плиточного вида; пустой, если фото не загружали
     * @param model модель; в нее добавляются списки категорий, состояний и статусов, если форма показывается снова
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение о добавлении единицы и
     *          результат загрузки фото
     * @return имя шаблона inventory/form при ошибке заполнения или занятом инвентарном номере, иначе перенаправление
     *          на {@code /inventory}
     */
    @PostMapping("/inventory/new")
    public String create(@Valid @ModelAttribute("form") ItemForm form,
                         BindingResult result,
                         @RequestParam(name = "photo", required = false) MultipartFile photo,
                         Model model,
                         RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) {
            return formPage(model);
        }
        Saved saved;
        try {
            saved = inventoryService.save(null, form.getInventoryNumber(), form.getName(), form.getCategoryId(),
                    form.getSize(), form.getCondition(), form.getStatus());
        } catch (OperationNotAllowedException ex) {
            result.rejectValue("inventoryNumber", "item.number", ex.getMessage());
            return formPage(model);
        }
        redirectAttributes.addFlashAttribute("success", "Единица инвентаря добавлена");
        photoService.storeQuietly(saved.item().getId(), photo, redirectAttributes);
        return "redirect:/inventory";
    }

    /**
     * Открывает форму с данными единицы инвентаря по адресу {@code /inventory/{id}/edit} (GET); страница доступна
     * только сотруднику и показывает текущее фото единицы. Если единицы с таким номером нет, общий обработчик ошибок
     * показывает страницу 404.
     *
     * @param id идентификатор единицы инвентаря из адреса
     * @param model модель, в которую добавляются форма с данными единицы, идентификатор единицы, признак наличия фото
     *          и списки категорий, состояний и статусов
     * @return имя шаблона inventory/form — форма единицы инвентаря
     */
    @GetMapping("/inventory/{id}/edit")
    public String editForm(@PathVariable Long id, Model model) {
        InventoryItem item = inventoryService.get(id);
        ItemForm form = new ItemForm();
        form.setInventoryNumber(item.getInventoryNumber());
        form.setName(item.getName());
        form.setCategoryId(item.getCategory().getId());
        form.setSize(item.getSize());
        form.setCondition(item.getCondition());
        form.setStatus(item.getStatus());
        model.addAttribute("form", form);
        return formPage(model, id);
    }

    /**
     * Правка единицы: данные, загрузка нового фото или удаление прежнего. Сообщение
     * «Изменения сохранены» появляется, только если изменились данные или фото.
     *
     * @param id идентификатор изменяемой единицы инвентаря из адреса
     * @param form данные формы единицы инвентаря: инвентарный номер, название, категория, размер, состояние и статус
     * @param result результаты проверки полей формы; в них добавляется ошибка занятого инвентарного номера
     * @param photo загруженный файл нового фото инвентаря; пустой, если фото не меняли
     * @param removePhoto признак удаления прежнего фото: не null, если отмечен флажок удаления
     * @param model модель; в нее добавляются данные единицы и списки категорий, состояний и статусов, если форма
     *          показывается снова
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение о сохранении и результат
     *          загрузки фото
     * @return имя шаблона inventory/form при ошибке заполнения или занятом инвентарном номере, иначе перенаправление
     *          на {@code /inventory}
     */
    @PostMapping("/inventory/{id}/edit")
    public String edit(@PathVariable Long id,
                       @Valid @ModelAttribute("form") ItemForm form,
                       BindingResult result,
                       @RequestParam(name = "photo", required = false) MultipartFile photo,
                       @RequestParam(name = "removePhoto", required = false) String removePhoto,
                       Model model,
                       RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) {
            return formPage(model, id);
        }
        boolean changed;
        try {
            changed = inventoryService.save(id, form.getInventoryNumber(), form.getName(), form.getCategoryId(),
                    form.getSize(), form.getCondition(), form.getStatus()).changed();
        } catch (OperationNotAllowedException ex) {
            result.rejectValue("inventoryNumber", "item.number", ex.getMessage());
            return formPage(model, id);
        }
        boolean photoChanged = false;
        if (removePhoto != null) {
            photoChanged = photoService.delete(id);
        } else {
            photoChanged = photoService.storeQuietly(id, photo, redirectAttributes);
        }
        if (changed || photoChanged) {
            redirectAttributes.addFlashAttribute("success", SAVED);
        }
        return "redirect:/inventory";
    }

    /**
     * Удаляет единицу инвентаря по запросу на {@code /inventory/{id}/delete} (POST); действие доступно только
     * сотруднику. Если единица указана хотя бы в одной аренде, база не дает ее удалить, и открывается каталог с
     * сообщением об ошибке, иначе — с сообщением об удалении.
     *
     * @param id идентификатор удаляемой единицы инвентаря из адреса
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение об удалении или об отказе
     * @return перенаправление на {@code /inventory} — каталог
     */
    @PostMapping("/inventory/{id}/delete")
    public String delete(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            inventoryService.delete(id);
            redirectAttributes.addFlashAttribute("success", "Единица инвентаря удалена");
        } catch (OperationNotAllowedException ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/inventory";
    }

    /**
     * Подготавливает страницу формы новой единицы инвентаря: та же страница, что и для правки, но без текущего фото
     * единицы.
     *
     * @param model модель, в которую добавляются списки категорий, состояний и статусов
     * @return имя шаблона inventory/form — форма единицы инвентаря
     */
    private String formPage(Model model) {
        return formPage(model, null);
    }

    /**
     * Страница формы единицы. Для существующей единицы показывается текущее фото.
     *
     * @param model модель, в которую добавляются списки категорий, состояний и статусов
     * @param itemId идентификатор единицы инвентаря; null для новой единицы
     * @return имя шаблона inventory/form — форма единицы инвентаря
     */
    private String formPage(Model model, Long itemId) {
        if (itemId != null) {
            model.addAttribute("itemId", itemId);
            model.addAttribute("hasPhoto", itemId != null && photoService.get(itemId).isPresent());
        }
        model.addAttribute("categories", inventoryService.categories());
        model.addAttribute("conditions", InventoryItem.Condition.values());
        model.addAttribute("statuses", InventoryItem.Status.values());
        model.addAttribute("maxPhotoBytes", PhotoService.MAX_FILE_BYTES);
        return "inventory/form";
    }

    // ------------------------------------------------------------------ категории и тарифы

    /**
     * Открывает список категорий с тарифами по адресу {@code /tariffs} (GET); страница доступна только сотруднику.
     * Список можно искать по названию категории, а параметр edit подставляет в форму тариф выбранной категории для
     * изменения.
     *
     * @param search текст поиска по названию категории; без параметра выводятся все категории
     * @param edit идентификатор категории, тариф которой нужно изменить, или null для формы новой категории
     * @param model модель, в которую добавляются форма тарифа, список тарифов и число единиц в каждой категории
     * @return имя шаблона inventory/tariffs — категории и тарифы
     */
    @GetMapping("/tariffs")
    public String tariffs(@RequestParam(required = false) String search,
                          @RequestParam(required = false) Long edit,
                          Model model) {
        TariffForm form = new TariffForm();
        if (edit != null) {
            Tariff tariff = inventoryService.getTariff(edit);
            form.setCategoryId(edit);
            form.setName(tariff.getCategory().getName());
            form.setPricePerHour(tariff.getPricePerHour());
            form.setPricePerDay(tariff.getPricePerDay());
        }
        model.addAttribute("form", form);
        return tariffsPage(search, model);
    }

    /**
     * Сохраняет новую категорию с тарифом ({@code /tariffs/new}) или изменяет название и цены существующей ({@code
     * /tariffs/{id}/edit}), метод POST; действие доступно только сотруднику. При ошибке заполнения, повторяющемся
     * названии или цене не больше нуля страница открывается снова с сообщением, иначе — список категорий с сообщением
     * об успехе.
     *
     * @param id идентификатор изменяемой категории из адреса или null при добавлении новой
     * @param form данные формы тарифа: название категории, цена за час и цена за сутки
     * @param result результаты проверки полей формы
     * @param model модель; в нее добавляются отправленная форма, список тарифов и число единиц по категориям, если
     *          страница показывается снова
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение о добавлении категории или о
     *          сохранении изменений
     * @return имя шаблона inventory/tariffs при ошибке, иначе перенаправление на {@code /tariffs}
     */
    @PostMapping({"/tariffs/new", "/tariffs/{id}/edit"})
    public String saveTariff(@PathVariable(required = false) Long id,
                             @Valid @ModelAttribute("form") TariffForm form,
                             BindingResult result,
                             Model model,
                             RedirectAttributes redirectAttributes) {
        if (result.hasErrors()) {
            model.addAttribute("form", form);
            return tariffsPage(null, model);
        }
        boolean changed;
        try {
            changed = inventoryService.saveCategory(id, form.getName(), form.getPricePerHour(), form.getPricePerDay());
        } catch (OperationNotAllowedException ex) {
            result.rejectValue("name", "tariff.name", ex.getMessage());
            model.addAttribute("form", form);
            return tariffsPage(null, model);
        }
        if (id == null) {
            redirectAttributes.addFlashAttribute("success", "Категория с тарифом добавлена");
        } else if (changed) {
            // сообщение показывается, только если название или цены действительно изменились
            redirectAttributes.addFlashAttribute("success", SAVED);
        }
        return "redirect:/tariffs";
    }

    /**
     * Удаляет категорию вместе с ее тарифом по запросу на {@code /tariffs/{id}/delete} (POST); действие доступно
     * только сотруднику. Категория, в которой есть инвентарь, не удаляется: тогда список открывается с сообщением об
     * ошибке, иначе — с сообщением об удалении.
     *
     * @param id идентификатор удаляемой категории из адреса
     * @param redirectAttributes атрибуты перенаправления: в них добавляется сообщение об удалении или об отказе
     * @return перенаправление на {@code /tariffs} — список категорий и тарифов
     */
    @PostMapping("/tariffs/{id}/delete")
    public String deleteTariff(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            inventoryService.deleteCategory(id);
            redirectAttributes.addFlashAttribute("success", "Категория с тарифом удалена");
        } catch (OperationNotAllowedException ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/tariffs";
    }

    /**
     * Заполняет страницу категорий и тарифов: список тарифов по строке поиска, число единиц в каждой категории и сама
     * строка поиска.
     *
     * @param search текст поиска по названию категории; может быть null, тогда выводятся все категории
     * @param model модель, в которую добавляются список тарифов, число единиц по категориям и строка поиска
     * @return имя шаблона inventory/tariffs — категории и тарифы
     */
    private String tariffsPage(String search, Model model) {
        model.addAttribute("tariffs", inventoryService.tariffs(search));
        model.addAttribute("itemCounts", inventoryService.itemCounts());
        model.addAttribute("search", search);
        return "inventory/tariffs";
    }

    // ------------------------------------------------------------------ формы

    /** Данные формы единицы инвентаря. */
    public static class ItemForm {

        @NotBlank(message = "Введите инвентарный номер")
        @Size(max = 30, message = "Инвентарный номер не длиннее 30 символов")
        private String inventoryNumber = "";

        @NotBlank(message = "Введите название")
        @Size(max = 150, message = "Название не длиннее 150 символов")
        private String name = "";

        @NotNull(message = "Выберите категорию")
        private Long categoryId;

        @NotBlank(message = "Введите размер или другой параметр")
        @Size(max = 20, message = "Размер не длиннее 20 символов")
        private String size = "";

        @NotNull
        private InventoryItem.Condition condition = InventoryItem.Condition.GOOD;

        @NotNull
        private InventoryItem.Status status = InventoryItem.Status.AVAILABLE;

        /** Создает пустую форму единицы инвентаря с состоянием «Хорошее» и статусом «Доступна». */
        public ItemForm() {
        }

        /**
         * Возвращает инвентарный номер единицы из формы.
         *
         * @return инвентарный номер — обязательное поле не длиннее 30 символов, уникальное для каждой единицы
         */
        public String getInventoryNumber() {
            return inventoryNumber;
        }

        /**
         * Задает инвентарный номер единицы в форме.
         *
         * @param inventoryNumber инвентарный номер — обязательное поле не длиннее 30 символов, уникальное для каждой
         *          единицы
         */
        public void setInventoryNumber(String inventoryNumber) {
            this.inventoryNumber = inventoryNumber;
        }

        /**
         * Возвращает название единицы инвентаря из формы.
         *
         * @return название единицы — обязательное поле не длиннее 150 символов
         */
        public String getName() {
            return name;
        }

        /**
         * Задает название единицы инвентаря в форме.
         *
         * @param name название единицы — обязательное поле не длиннее 150 символов
         */
        public void setName(String name) {
            this.name = name;
        }

        /**
         * Возвращает идентификатор категории, к которой относится единица инвентаря.
         *
         * @return идентификатор категории — поле обязательно для выбора
         */
        public Long getCategoryId() {
            return categoryId;
        }

        /**
         * Задает идентификатор категории, к которой относится единица инвентаря.
         *
         * @param categoryId идентификатор категории — поле обязательно для выбора
         */
        public void setCategoryId(Long categoryId) {
            this.categoryId = categoryId;
        }

        /**
         * Возвращает размер или другой параметр единицы инвентаря из формы.
         *
         * @return размер или другой параметр единицы — обязательное поле не длиннее 20 символов
         */
        public String getSize() {
            return size;
        }

        /**
         * Задает размер или другой параметр единицы инвентаря в форме.
         *
         * @param size размер или другой параметр единицы — обязательное поле не длиннее 20 символов
         */
        public void setSize(String size) {
            this.size = size;
        }

        /**
         * Возвращает состояние единицы инвентаря из формы; по умолчанию «Хорошее».
         *
         * @return физическое состояние единицы: новое, хорошее, изношенное или требует ремонта
         */
        public InventoryItem.Condition getCondition() {
            return condition;
        }

        /**
         * Задает состояние единицы инвентаря в форме.
         *
         * @param condition физическое состояние единицы: новое, хорошее, изношенное или требует ремонта
         */
        public void setCondition(InventoryItem.Condition condition) {
            this.condition = condition;
        }

        /**
         * Возвращает статус единицы инвентаря из формы; по умолчанию «Доступна».
         *
         * @return статус единицы: доступна, в ремонте или списана; выдавать можно только доступную
         */
        public InventoryItem.Status getStatus() {
            return status;
        }

        /**
         * Задает статус единицы инвентаря в форме.
         *
         * @param status статус единицы: доступна, в ремонте или списана; выдавать можно только доступную
         */
        public void setStatus(InventoryItem.Status status) {
            this.status = status;
        }

    }

    /** Данные формы категории с тарифом. */
    public static class TariffForm {

        private Long categoryId;

        @NotBlank(message = "Введите название категории")
        @Size(max = 100, message = "Название не длиннее 100 символов")
        private String name = "";

        @NotNull(message = "Введите цену за час")
        @DecimalMin(value = "0.01", message = "Цена должна быть больше нуля")
        @Digits(integer = 8, fraction = 2, message = "Не более 8 цифр до запятой и двух после")
        private BigDecimal pricePerHour;

        @NotNull(message = "Введите цену за сутки")
        @DecimalMin(value = "0.01", message = "Цена должна быть больше нуля")
        @Digits(integer = 8, fraction = 2, message = "Не более 8 цифр до запятой и двух после")
        private BigDecimal pricePerDay;

        /**
         * Создает пустую форму категории с тарифом: название равно пустой строке, идентификатор категории и цены не
         * заданы.
         */
        public TariffForm() {
        }

        /**
         * Возвращает идентификатор категории, тариф которой изменяется.
         *
         * @return идентификатор изменяемой категории или null для новой категории
         */
        public Long getCategoryId() {
            return categoryId;
        }

        /**
         * Задает идентификатор категории, тариф которой изменяется.
         *
         * @param categoryId идентификатор изменяемой категории или null для новой категории
         */
        public void setCategoryId(Long categoryId) {
            this.categoryId = categoryId;
        }

        /**
         * Возвращает название категории из формы.
         *
         * @return название категории — обязательное поле не длиннее 100 символов, уникальное в каталоге
         */
        public String getName() {
            return name;
        }

        /**
         * Задает название категории в форме.
         *
         * @param name название категории — обязательное поле не длиннее 100 символов, уникальное в каталоге
         */
        public void setName(String name) {
            this.name = name;
        }

        /**
         * Возвращает цену за час по тарифу категории.
         *
         * @return цена за час — обязательное число больше нуля, не более 8 цифр до запятой и двух после
         */
        public BigDecimal getPricePerHour() {
            return pricePerHour;
        }

        /**
         * Задает цену за час по тарифу категории.
         *
         * @param pricePerHour цена за час — обязательное число больше нуля, не более 8 цифр до запятой и двух после
         */
        public void setPricePerHour(BigDecimal pricePerHour) {
            this.pricePerHour = pricePerHour;
        }

        /**
         * Возвращает цену за сутки по тарифу категории.
         *
         * @return цена за сутки — обязательное число больше нуля, не более 8 цифр до запятой и двух после
         */
        public BigDecimal getPricePerDay() {
            return pricePerDay;
        }

        /**
         * Задает цену за сутки по тарифу категории.
         *
         * @param pricePerDay цена за сутки — обязательное число больше нуля, не более 8 цифр до запятой и двух после
         */
        public void setPricePerDay(BigDecimal pricePerDay) {
            this.pricePerDay = pricePerDay;
        }

    }

}
