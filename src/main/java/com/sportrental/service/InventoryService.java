package com.sportrental.service;

import com.sportrental.exception.OperationNotAllowedException;
import com.sportrental.exception.ResourceNotFoundException;
import com.sportrental.model.Category;
import com.sportrental.model.InventoryItem;
import com.sportrental.model.Tariff;
import com.sportrental.repository.CategoryRepository;
import com.sportrental.repository.InventoryItemRepository;
import com.sportrental.repository.TariffRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Каталог инвентаря: поиск, фильтрация, добавление, правка и удаление единиц,
 * а также ведение категорий и тарифов. Изменять каталог может только сотрудник.
 */
@Service
public class InventoryService {

    private final InventoryItemRepository inventoryItemRepository;
    private final CategoryRepository categoryRepository;
    private final TariffRepository tariffRepository;

    /**
     * Создает службу каталога инвентаря.
     *
     * @param inventoryItemRepository хранилище единиц инвентаря
     * @param categoryRepository хранилище категорий
     * @param tariffRepository хранилище тарифов
     */
    public InventoryService(InventoryItemRepository inventoryItemRepository,
                            CategoryRepository categoryRepository,
                            TariffRepository tariffRepository) {
        this.inventoryItemRepository = inventoryItemRepository;
        this.categoryRepository = categoryRepository;
        this.tariffRepository = tariffRepository;
    }

    // ------------------------------------------------------------------ чтение каталога

    /**
     * Каталог с поиском, фильтрами по категории, состоянию и статусу, сортировкой и страницами.
     *
     * @param search строка поиска по названию, инвентарному номеру и размеру; пустая строка или null означают, что
     *          фильтр не нужен
     * @param categoryId идентификатор категории — фильтр; null означает все категории
     * @param condition состояние единицы — фильтр; null означает любое состояние
     * @param status статус единицы — фильтр; null означает любой статус
     * @param pageable параметры страницы: номер, размер и сортировка
     * @return страница единиц инвентаря, подошедших под условия; пустая, если совпадений нет; при номере страницы за
     *          пределами списка — последняя существующая страница
     */
    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public Page<InventoryItem> search(String search, Long categoryId, InventoryItem.Condition condition,
                                      InventoryItem.Status status, Pageable pageable) {
        return ListParams.fetch(pageable, page -> inventoryItemRepository.search(
                ListParams.pattern(search), categoryId, condition, status, page));
    }

    /**
     * Загружает единицу инвентаря по идентификатору. Если единицы с таким идентификатором нет, выбрасывается
     * ResourceNotFoundException, и пользователь видит страницу 404.
     *
     * @param id идентификатор единицы инвентаря
     * @return единица инвентаря, никогда не null
     * @throws ResourceNotFoundException если единица инвентаря с таким идентификатором не найдена
     */
    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public InventoryItem get(Long id) {
        return inventoryItemRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Единица инвентаря не найдена"));
    }

    /**
     * Единицы, которые можно выдать, для списка выбора в формах аренды.
     *
     * @return единицы со статусом «Доступна» по алфавиту названия; пустой список, если доступных единиц нет
     */
    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public List<InventoryItem> availableItems() {
        return inventoryItemRepository.findByStatusOrderByName(InventoryItem.Status.AVAILABLE);
    }

    /**
     * Категории по алфавиту, для фильтра и формы единицы инвентаря.
     *
     * @return все категории по алфавиту названия; пустой список, если категорий нет
     */
    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public List<Category> categories() {
        return categoryRepository.findAllByOrderByNameAsc();
    }

    // ------------------------------------------------------------------ единицы инвентаря

    /**
     * Результат сохранения единицы: сама единица и признак того, что данные изменились.
     *
     * @param item сохраненная единица инвентаря
     * @param changed признак изменения: true для новой единицы или если изменилось хотя бы одно поле, иначе false
     */
    public record Saved(InventoryItem item, boolean changed) {
    }

    /**
     * Добавление новой единицы или правка существующей. Инвентарный номер должен быть уникальным.
     * Признак changed истинен для новой единицы или если хотя бы одно поле изменилось: по нему
     * страница решает, показывать ли сообщение «Изменения сохранены».
     *
     * @param id идентификатор редактируемой единицы или null для новой
     * @param inventoryNumber инвентарный номер; пробелы по краям обрезаются, номер должен быть уникальным
     * @param name название единицы; пробелы по краям обрезаются
     * @param categoryId идентификатор категории, к которой относится единица
     * @param size размер или другой параметр единицы; пробелы по краям обрезаются
     * @param condition физическое состояние единицы
     * @param status статус единицы
     * @return сохраненная единица и признак изменения: changed равен true для новой единицы или если изменилось хотя
     *          бы одно поле
     * @throws OperationNotAllowedException если инвентарный номер уже занят другой единицей
     * @throws ResourceNotFoundException если не найдена категория или редактируемая единица
     */
    @Transactional
    @PreAuthorize("hasRole('STAFF')")
    public Saved save(Long id, String inventoryNumber, String name, Long categoryId, String size,
                      InventoryItem.Condition condition, InventoryItem.Status status) {
        String number = inventoryNumber.trim();
        InventoryItem sameNumber = inventoryItemRepository.findByInventoryNumberIgnoreCase(number).orElse(null);
        if (sameNumber != null && !sameNumber.getId().equals(id)) {
            throw new OperationNotAllowedException("Инвентарный номер «" + number + "» уже занят");
        }
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Категория не найдена"));
        if (id == null) {
            InventoryItem item = new InventoryItem();
            item.setInventoryNumber(number);
            item.setName(name.trim());
            item.setSize(size.trim());
            item.setCategory(category);
            item.setCondition(condition);
            item.setStatus(status);
            return new Saved(inventoryItemRepository.save(item), true);
        }
        InventoryItem item = get(id);
        boolean changed = !item.getInventoryNumber().equals(number)
                || !item.getName().equals(name.trim())
                || !item.getSize().equals(size.trim())
                || !item.getCategory().getId().equals(category.getId())
                || item.getCondition() != condition
                || item.getStatus() != status;
        if (changed) {
            item.setInventoryNumber(number);
            item.setName(name.trim());
            item.setSize(size.trim());
            item.setCategory(category);
            item.setCondition(condition);
            item.setStatus(status);
        }
        return new Saved(item, changed);
    }

    /**
     * Удаление единицы. База не позволяет удалить инвентарь, который указан хотя бы в одной
     * аренде, поэтому отказ приходит от ограничения внешнего ключа и объясняется сообщением.
     *
     * @param id идентификатор единицы инвентаря
     * @throws OperationNotAllowedException если единица указана хотя бы в одной аренде
     * @throws ResourceNotFoundException если единица инвентаря с таким идентификатором не найдена
     */
    @Transactional
    @PreAuthorize("hasRole('STAFF')")
    public void delete(Long id) {
        InventoryItem item = get(id);
        try {
            inventoryItemRepository.delete(item);
            inventoryItemRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw new OperationNotAllowedException("Инвентарь «" + item.getName() + "» указан в арендах, удалить его нельзя."
                    + " Если он больше не выдается, установите статус «Списана».");
        }
    }

    // ------------------------------------------------------------------ категории и тарифы

    /**
     * Тарифы вместе с категориями, с поиском по названию категории.
     *
     * @param search строка поиска по названию категории; пустая строка или null означают все тарифы
     * @return тарифы вместе с категориями; пустой список, если ничего не найдено
     */
    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('STAFF')")
    public List<Tariff> tariffs(String search) {
        return tariffRepository.searchWithCategory(ListParams.pattern(search));
    }

    /**
     * Число единиц инвентаря в каждой категории, ключ — id категории.
     *
     * @return карта «идентификатор категории — число единиц»; категории без единиц в карту не входят, при пустом
     *          каталоге карта пустая
     */
    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('STAFF')")
    public Map<Long, Long> itemCounts() {
        Map<Long, Long> counts = new HashMap<>();
        for (Object[] row : inventoryItemRepository.countByCategory()) {
            counts.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
        }
        return counts;
    }

    /**
     * Загружает тариф категории по идентификатору категории, например для формы правки цен. Если у категории нет
     * тарифа, выбрасывается ResourceNotFoundException, и пользователь видит страницу 404.
     *
     * @param categoryId идентификатор категории
     * @return тариф категории, никогда не null
     * @throws ResourceNotFoundException если у категории нет тарифа
     */
    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('STAFF')")
    public Tariff getTariff(Long categoryId) {
        return tariffRepository.findByCategoryId(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Тариф не найден"));
    }

    /**
     * Новая категория с тарифом либо изменение названия и цен существующей. Возвращает true
     * для новой категории или если название или цены изменились.
     *
     * @param categoryId идентификатор редактируемой категории или null для новой
     * @param name название категории; пробелы по краям обрезаются
     * @param pricePerHour цена часа; должна быть задана и больше нуля
     * @param pricePerDay цена суток; должна быть задана и больше нуля
     * @return true для новой категории или если изменилось название либо цены; false, если данные совпали с прежними
     * @throws OperationNotAllowedException если цена часа или суток не задана или не больше нуля либо название уже
     *          занято другой категорией
     * @throws ResourceNotFoundException если редактируемая категория не найдена
     */
    @Transactional
    @PreAuthorize("hasRole('STAFF')")
    public boolean saveCategory(Long categoryId, String name, BigDecimal pricePerHour, BigDecimal pricePerDay) {
        String title = name.trim();
        if (pricePerHour == null || pricePerHour.signum() <= 0 || pricePerDay == null || pricePerDay.signum() <= 0) {
            throw new OperationNotAllowedException("Цены за час и за сутки должны быть больше нуля");
        }
        Category sameName = categoryRepository.findByNameIgnoreCase(title).orElse(null);
        if (sameName != null && !sameName.getId().equals(categoryId)) {
            throw new OperationNotAllowedException("Категория «" + title + "» уже существует");
        }
        if (categoryId == null) {
            Category category = new Category();
            category.setName(title);
            Tariff tariff = new Tariff();
            tariff.setCategory(categoryRepository.save(category));
            tariff.setPricePerHour(pricePerHour);
            tariff.setPricePerDay(pricePerDay);
            tariffRepository.save(tariff);
            return true;
        }
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Категория не найдена"));
        Tariff tariff = tariffRepository.findByCategoryId(categoryId).orElseGet(Tariff::new);
        boolean changed = !category.getName().equals(title)
                || tariff.getPricePerHour() == null || tariff.getPricePerHour().compareTo(pricePerHour) != 0
                || tariff.getPricePerDay() == null || tariff.getPricePerDay().compareTo(pricePerDay) != 0;
        if (changed) {
            category.setName(title);
            tariff.setCategory(categoryRepository.save(category));
            tariff.setPricePerHour(pricePerHour);
            tariff.setPricePerDay(pricePerDay);
            tariffRepository.save(tariff);
        }
        return changed;
    }

    /**
     * Удаление категории вместе с ее тарифом. Категория, в которой есть инвентарь, не удаляется.
     *
     * @param categoryId идентификатор категории
     * @throws OperationNotAllowedException если в категории есть единицы инвентаря
     * @throws ResourceNotFoundException если категория не найдена
     */
    @Transactional
    @PreAuthorize("hasRole('STAFF')")
    public void deleteCategory(Long categoryId) {
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Категория не найдена"));
        tariffRepository.findByCategoryId(categoryId).ifPresent(tariffRepository::delete);
        try {
            categoryRepository.delete(category);
            categoryRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw new OperationNotAllowedException(
                    "В категории «" + category.getName() + "» есть инвентарь, удалить ее нельзя.");
        }
    }

}
