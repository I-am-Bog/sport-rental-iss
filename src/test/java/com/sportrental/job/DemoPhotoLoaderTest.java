package com.sportrental.job;

import com.sportrental.model.ItemPhoto;
import com.sportrental.repository.InventoryItemRepository;
import com.sportrental.repository.ItemPhotoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import static com.sportrental.testsupport.Fixtures.category;
import static com.sportrental.testsupport.Fixtures.item;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Проверка загрузки демонстрационных фото: берется файл с именем инвентарного номера,
 * свои фото сотрудника не заменяются, отсутствующий файл пропускается.
 */
@ExtendWith(MockitoExtension.class)
class DemoPhotoLoaderTest {

    @Mock private ItemPhotoRepository photoRepository;
    @Mock private InventoryItemRepository itemRepository;

    private DemoPhotoLoader loader;

    /** Создает загрузчик демо-фото с заглушками хранилищ фото и инвентаря. */
    @BeforeEach
    void setUp() {
        loader = new DemoPhotoLoader(photoRepository, itemRepository);
    }

    /**
     * Читает из ресурсов приложения демонстрационное фото единицы по ее инвентарному номеру — тот же файл, который
     * берет загрузчик.
     *
     * @param inventoryNumber инвентарный номер единицы, фото которой читается
     * @return байты файла демонстрационного фото
     * @throws IOException если файл фото не удалось прочитать
     */
    private static byte[] demo(String inventoryNumber) throws IOException {
        try (InputStream input = DemoPhotoLoaderTest.class.getResourceAsStream(
                "/demo-photos/" + inventoryNumber + ".jpg")) {
            return input.readAllBytes();
        }
    }

    /**
     * Фото берется по инвентарному номеру и сохраняется с типом JPEG.
     *
     * @throws IOException если демонстрационное фото не удалось прочитать
     */
    @Test
    @DisplayName("фото берется по инвентарному номеру и сохраняется с типом JPEG")
    void loads() throws IOException {
        when(itemRepository.findAll()).thenReturn(List.of(
                item(1L, "BIKE-001", "Велосипед", category(4L, "Велосипеды"))));

        loader.load();

        ArgumentCaptor<ItemPhoto> captor = ArgumentCaptor.forClass(ItemPhoto.class);
        verify(photoRepository).save(captor.capture());
        assertEquals(1L, captor.getValue().getItemId());
        assertEquals("image/jpeg", captor.getValue().getContentType());
        assertArrayEquals(demo("BIKE-001"), captor.getValue().getData());
    }

    /** Если у единицы уже есть фото, оно не заменяется. */
    @Test
    @DisplayName("если у единицы уже есть фото, оно не заменяется")
    void keepsOwnPhoto() {
        when(itemRepository.findAll()).thenReturn(List.of(
                item(2L, "SKI-002", "Лыжи", category(1L, "Лыжи"))));
        when(photoRepository.existsByItemId(2L)).thenReturn(true);

        loader.load();

        verify(photoRepository, never()).save(any(ItemPhoto.class));
    }

    /** Для единицы без файла фото не создается. */
    @Test
    @DisplayName("для единицы без файла фото не создается")
    void noFile() {
        when(itemRepository.findAll()).thenReturn(List.of(
                item(3L, "UNKNOWN-000", "Прочее", category(1L, "Лыжи"))));

        loader.load();

        verify(photoRepository, never()).save(any(ItemPhoto.class));
        verify(photoRepository).existsByItemId(3L);
    }

    /** Загружаются фото всех единиц, у которых есть файл и нет своего фото. */
    @Test
    @DisplayName("загружаются фото всех единиц, у которых есть файл и нет своего фото")
    void everyItem() {
        when(itemRepository.findAll()).thenReturn(List.of(
                item(1L, "SKI-001", "Лыжи", category(1L, "Лыжи")),
                item(2L, "SKATE-002", "Коньки", category(3L, "Лыжные ботинки")),
                item(3L, "BOARD-003", "Сноуборд", category(2L, "Сноуборды"))));
        when(photoRepository.existsByItemId(1L)).thenReturn(false);
        when(photoRepository.existsByItemId(2L)).thenReturn(true);
        when(photoRepository.existsByItemId(3L)).thenReturn(false);

        loader.load();

        ArgumentCaptor<ItemPhoto> captor = ArgumentCaptor.forClass(ItemPhoto.class);
        verify(photoRepository, times(2)).save(captor.capture());
        assertEquals(List.of(1L, 3L), captor.getAllValues().stream().map(ItemPhoto::getItemId).toList());
    }

    /** Без единиц инвентаря ничего не загружается. */
    @Test
    @DisplayName("без единиц инвентаря ничего не загружается")
    void noItems() {
        when(itemRepository.findAll()).thenReturn(List.of());

        loader.load();

        verifyNoInteractions(photoRepository);
    }

    /** Файл демо-фото может не читаться: ошибка не прерывает запуск приложения, а фото единицы пропускается. */
    @Test
    @DisplayName("если файл демо-фото не читается, ошибка записывается в журнал, а фото пропускается")
    void unreadableFile() {
        when(itemRepository.findAll()).thenReturn(List.of(
                item(1L, "BIKE-001", "Велосипед", category(5L, "Велосипеды"))));

        // конструктор ClassPathResource заменяется заглушкой: файл вроде бы есть, но не открывается
        try (MockedConstruction<ClassPathResource> ignored = mockConstruction(ClassPathResource.class,
                (resource, context) -> {
                    when(resource.exists()).thenReturn(true);
                    when(resource.getInputStream()).thenThrow(new IOException("Файл поврежден"));
                })) {
            loader.load();
        }

        verify(photoRepository, never()).save(any(ItemPhoto.class));
        verify(photoRepository).existsByItemId(1L);
    }

}
