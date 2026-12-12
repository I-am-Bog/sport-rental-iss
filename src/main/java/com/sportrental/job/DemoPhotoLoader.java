package com.sportrental.job;

import com.sportrental.model.ItemPhoto;
import com.sportrental.repository.InventoryItemRepository;
import com.sportrental.repository.ItemPhotoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

/**
 * Демонстрационные фото для плиточного вида каталога. Для единиц демонстрационных данных
 * из папки demo-photos классов берется картинка с именем вида SKI-001.jpg (инвентарный номер)
 * и сохраняется, если у единицы еще нет фото. Свои фото, загруженные сотрудником,
 * не заменяются. К папке demo-photos прилагается файл с описанием.
 */
@Component
public class DemoPhotoLoader {

    private static final Logger log = LoggerFactory.getLogger(DemoPhotoLoader.class);

    private final ItemPhotoRepository photoRepository;
    private final InventoryItemRepository itemRepository;

    /**
     * Создает загрузчик и получает хранилища фото и инвентаря.
     *
     * @param photoRepository хранилище фото, в него сохраняются демонстрационные картинки
     * @param itemRepository хранилище инвентаря, по нему перебираются единицы
     */
    public DemoPhotoLoader(ItemPhotoRepository photoRepository, InventoryItemRepository itemRepository) {
        this.photoRepository = photoRepository;
        this.itemRepository = itemRepository;
    }

    /**
     * После запуска приложения сохраняет демонстрационные фото для тех единиц демонстрационных данных, у которых их
     * еще нет.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void load() {
        int loaded = 0;
        for (var item : itemRepository.findAll()) {
            if (photoRepository.existsByItemId(item.getId())) {
                continue;
            }
            Optional<byte[]> picture = read(item.getInventoryNumber());
            if (picture.isEmpty()) {
                continue;
            }
            ItemPhoto photo = new ItemPhoto();
            photo.setItemId(item.getId());
            photo.setData(picture.get());
            photo.setContentType("image/jpeg");
            photoRepository.save(photo);
            loaded++;
        }
        if (loaded > 0) {
            log.info("Загружено демонстрационных фото инвентаря: {}", loaded);
        }
    }

    /**
     * Читает демонстрационное фото единицы из classpath по имени файла вида инвентарный номер с расширением jpg. Если
     * файла нет или он не читается, ошибки не возникает: возвращается пустой Optional.
     *
     * @param inventoryNumber инвентарный номер единицы, по нему строится имя файла в папке demo-photos
     * @return содержимое файла JPEG или Optional.empty, если файла нет или его не удалось прочитать
     */
    private Optional<byte[]> read(String inventoryNumber) {
        ClassPathResource resource = new ClassPathResource("demo-photos/" + inventoryNumber + ".jpg");
        if (!resource.exists()) {
            return Optional.empty();
        }
        try (InputStream input = resource.getInputStream()) {
            return Optional.of(input.readAllBytes());
        } catch (IOException ex) {
            log.warn("Не удалось прочитать демонстрационное фото {}", inventoryNumber, ex);
            return Optional.empty();
        }
    }

}
