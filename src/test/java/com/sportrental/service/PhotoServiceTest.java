package com.sportrental.service;

import com.sportrental.model.ItemPhoto;
import com.sportrental.repository.ItemPhotoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.zip.CRC32;

import static com.sportrental.testsupport.Checks.refused;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Проверка загрузки фото инвентаря: распознавание формата по содержимому, уменьшение
 * больших картинок, белый фон вместо прозрачности и сообщения об ошибках в файле.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PhotoServiceTest {

    private static final long ITEM_ID = 7L;

    @Mock private ItemPhotoRepository photoRepository;
    @Mock private RedirectAttributes redirectAttributes;

    private PhotoService service;

    /** Создает проверяемую службу фото с заглушкой хранилища, которая возвращает сохраняемое фото без изменений. */
    @BeforeEach
    void setUp() {
        service = new PhotoService(photoRepository);
        when(photoRepository.save(any(ItemPhoto.class))).thenAnswer(call -> call.getArgument(0));
    }

    // ------------------------------------------------------------------ подготовка картинок

    /**
     * Непрозрачная картинка с заданным цветом всех пикселей.
     *
     * @param width ширина картинки в пикселях
     * @param height высота картинки в пикселях
     * @param format формат файла, который записывает ImageIO: png, gif, jpg или bmp
     * @param rgb цвет всех пикселей в виде числа
     * @return байты картинки в заданном формате
     * @throws IOException если при записи картинки возникла ошибка ввода-вывода
     */
    private static byte[] picture(int width, int height, String format, int rgb) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                image.setRGB(x, y, rgb);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, format, out), "Кодировщик " + format + " недоступен");
        return out.toByteArray();
    }

    /**
     * Создает непрозрачную картинку PNG, все пиксели которой залиты синим цветом 0x3366CC.
     *
     * @param width ширина картинки в пикселях
     * @param height высота картинки в пикселях
     * @return байты картинки PNG
     * @throws IOException если кодировщик PNG не смог записать картинку
     */
    private static byte[] png(int width, int height) throws IOException {
        return picture(width, height, "png", 0x3366CC);
    }

    /**
     * Полностью прозрачная картинка: без белого фона она сохранилась бы черной.
     *
     * @param width ширина картинки в пикселях
     * @param height высота картинки в пикселях
     * @return байты прозрачной картинки PNG
     * @throws IOException если кодировщик PNG не смог записать картинку
     */
    private static byte[] transparentPng(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, "png", out));
        return out.toByteArray();
    }

    /**
     * Файл PNG, в котором есть только заголовок: размеры читаются, а картинка не декодируется.
     *
     * @param width ширина, записанная в заголовок
     * @param height высота, записанная в заголовок
     * @return 33 байта файла: сигнатура PNG и заголовок IHDR
     */
    private static byte[] pngHeader(int width, int height) {
        byte[] bytes = new byte[33];
        byte[] signature = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10};
        System.arraycopy(signature, 0, bytes, 0, signature.length);
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);
        buffer.putInt(8, 13);
        buffer.put(12, (byte) 'I');
        buffer.put(13, (byte) 'H');
        buffer.put(14, (byte) 'D');
        buffer.put(15, (byte) 'R');
        buffer.putInt(16, width);
        buffer.putInt(20, height);
        bytes[24] = 8;   // глубина цвета
        bytes[25] = 2;   // цветовая модель RGB без прозрачности
        bytes[26] = 0;   // метод сжатия
        bytes[27] = 0;   // фильтр
        bytes[28] = 0;   // чересстрочность выключена
        CRC32 crc = new CRC32();
        crc.update(bytes, 12, 17);
        buffer.putInt(29, (int) crc.getValue());
        return bytes;
    }

    /**
     * Читает картинку из массива байтов, как файл, полученный после преобразования в JPEG.
     *
     * @param jpeg байты картинки в формате JPEG или другом формате, который читает ImageIO
     * @return декодированное изображение
     * @throws IOException если байты не удалось прочитать как картинку
     */
    private static BufferedImage decode(byte[] jpeg) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(jpeg));
    }

    /**
     * Оборачивает байты в файл, полученный от формы, как при загрузке фото в приложении.
     *
     * @param name имя файла
     * @param bytes содержимое файла
     * @return загруженный файл с заданными именем, содержимым и типом application/octet-stream
     */
    private static MockMultipartFile photo(String name, byte[] bytes) {
        return new MockMultipartFile("photo", name, "application/octet-stream", bytes);
    }

    /** Группа тестов «приведение картинки к JPEG». */
    // ------------------------------------------------------------------ преобразование в JPEG

    @Nested
    @DisplayName("приведение картинки к JPEG")
    class Converting {

        /**
         * Большая картинка уменьшается до 900 пикселей по большей стороне.
         *
         * @throws IOException если тестовую картинку не удалось закодировать или прочитать
         */
        @Test
        @DisplayName("большая картинка уменьшается до 900 пикселей по большей стороне")
        void resized() throws IOException {
            BufferedImage image = decode(PhotoService.toJpeg(png(2000, 1000)));
            assertEquals(900, image.getWidth());
            assertEquals(450, image.getHeight());
        }

        /**
         * Высокая картинка уменьшается по высоте.
         *
         * @throws IOException если тестовую картинку не удалось закодировать или прочитать
         */
        @Test
        @DisplayName("высокая картинка уменьшается по высоте")
        void tallResized() throws IOException {
            BufferedImage image = decode(PhotoService.toJpeg(png(100, 1800)));
            assertEquals(50, image.getWidth());
            assertEquals(900, image.getHeight());
        }

        /**
         * Картинка ровно 900 пикселей не увеличивается и не уменьшается.
         *
         * @throws IOException если тестовую картинку не удалось закодировать или прочитать
         */
        @Test
        @DisplayName("картинка ровно 900 пикселей не увеличивается и не уменьшается")
        void limitKept() throws IOException {
            BufferedImage image = decode(PhotoService.toJpeg(png(900, 300)));
            assertEquals(900, image.getWidth());
            assertEquals(300, image.getHeight());
        }

        /**
         * Маленькая картинка сохраняется в прежних размерах, а файл имеет формат JPEG.
         *
         * @throws IOException если тестовую картинку не удалось закодировать или прочитать
         */
        @Test
        @DisplayName("маленькая картинка сохраняется в прежних размерах, а файл имеет формат JPEG")
        void smallKept() throws IOException {
            byte[] jpeg = PhotoService.toJpeg(png(40, 30));
            assertEquals(0xFF, jpeg[0] & 0xFF);
            assertEquals(0xD8, jpeg[1] & 0xFF);
            BufferedImage image = decode(jpeg);
            assertEquals(40, image.getWidth());
            assertEquals(30, image.getHeight());
        }

        /**
         * Цвет картинки сохраняется.
         *
         * @throws IOException если тестовую картинку не удалось закодировать или прочитать
         */
        @Test
        @DisplayName("цвет картинки сохраняется")
        void colorPreserved() throws IOException {
            BufferedImage image = decode(PhotoService.toJpeg(png(16, 16)));
            int red = (image.getRGB(8, 8) >> 16) & 0xFF;
            int green = (image.getRGB(8, 8) >> 8) & 0xFF;
            int blue = image.getRGB(8, 8) & 0xFF;
            assertTrue(Math.abs(red - 0x33) <= 12, "красный канал: " + red);
            assertTrue(Math.abs(green - 0x66) <= 12, "зеленый канал: " + green);
            assertTrue(Math.abs(blue - 0xCC) <= 12, "синий канал: " + blue);
        }

        /**
         * Прозрачный фон сохраняется белым, а не черным.
         *
         * @throws IOException если тестовую картинку не удалось закодировать или прочитать
         */
        @Test
        @DisplayName("прозрачный фон сохраняется белым, а не черным")
        void transparencyWhitened() throws IOException {
            int rgb = decode(PhotoService.toJpeg(transparentPng(20, 10))).getRGB(10, 5);
            assertTrue(((rgb >> 16) & 0xFF) >= 250, "красный канал: " + ((rgb >> 16) & 0xFF));
            assertTrue(((rgb >> 8) & 0xFF) >= 250, "зеленый канал: " + ((rgb >> 8) & 0xFF));
            assertTrue((rgb & 0xFF) >= 250, "синий канал: " + (rgb & 0xFF));
        }

        /**
         * Файлы GIF и JPEG принимаются тоже.
         *
         * @throws IOException если тестовую картинку GIF или JPEG не удалось закодировать или прочитать
         */
        @Test
        @DisplayName("файлы GIF и JPEG принимаются тоже")
        void otherFormats() throws IOException {
            BufferedImage fromGif = decode(PhotoService.toJpeg(picture(30, 20, "gif", 0xCC3333)));
            assertEquals(30, fromGif.getWidth());
            BufferedImage fromJpeg = decode(PhotoService.toJpeg(picture(30, 20, "jpg", 0x33CC33)));
            assertEquals(30, fromJpeg.getWidth());
        }

        /**
         * Демонстрационное фото из ресурсов приложения проходит обработку без увеличения.
         *
         * @throws IOException если демонстрационное фото из ресурсов приложения не удалось прочитать
         */
        @Test
        @DisplayName("демонстрационное фото из ресурсов приложения проходит обработку без увеличения")
        void demoPhoto() throws IOException {
            byte[] source;
            try (InputStream input = getClass().getResourceAsStream("/demo-photos/BIKE-001.jpg")) {
                source = input.readAllBytes();
            }
            BufferedImage image = decode(PhotoService.toJpeg(source));
            assertEquals(900, image.getWidth());
            assertEquals(600, image.getHeight());
        }
    }

    /** Группа тестов «файлы, которые не принимаются». */
    @Nested
    @DisplayName("файлы, которые не принимаются")
    class Rejecting {

        /**
         * Формат определяется по содержимому: BMP не принимается.
         *
         * @throws IOException если картинку BMP не удалось закодировать
         */
        @Test
        @DisplayName("формат определяется по содержимому: BMP не принимается")
        void bmp() throws IOException {
            refused("Фото должно быть в формате JPEG, PNG или GIF",
                    () -> PhotoService.toJpeg(picture(20, 20, "bmp", 0x112233)));
        }

        /** Файл, не являющийся картининой, не принимается. */
        @Test
        @DisplayName("файл, не являющийся картининой, не принимается")
        void garbage() {
            refused("Фото должно быть в формате JPEG, PNG или GIF",
                    () -> PhotoService.toJpeg("это не картинка".getBytes()));
            refused("Фото должно быть в формате JPEG, PNG или GIF", () -> PhotoService.toJpeg(new byte[0]));
        }

        /** Картинка больше 6000 пикселей по стороне не читается. */
        @Test
        @DisplayName("картинка больше 6000 пикселей по стороне не читается")
        void tooBig() {
            refused("Слишком большая картинка: до 6000 пикселей по стороне",
                    () -> PhotoService.toJpeg(pngHeader(7000, 100)));
            refused("Слишком большая картинка: до 6000 пикселей по стороне",
                    () -> PhotoService.toJpeg(pngHeader(100, 7001)));
        }

        /** Обрезанный файл не читается до конца. */
        @Test
        @DisplayName("обрезанный файл не читается до конца")
        void truncated() {
            assertThrows(IOException.class, () -> PhotoService.toJpeg(pngHeader(100, 80)));
        }
    }

    /** Группа тестов «сохранение фото». */
    @Nested
    @DisplayName("сохранение фото")
    class Storing {

        /**
         * Без файла ничего не сохраняется.
         *
         * @throws IOException если при подготовке пустых файлов возникла ошибка ввода-вывода
         */
        @Test
        @DisplayName("без файла ничего не сохраняется")
        void noFile() throws IOException {
            assertFalse(service.store(ITEM_ID, null));
            assertFalse(service.store(ITEM_ID, new MockMultipartFile("photo", new byte[0])));
            verify(photoRepository, never()).save(any(ItemPhoto.class));
        }

        /** Файл больше 5 МБ не принимается. */
        @Test
        @DisplayName("файл больше 5 МБ не принимается")
        void tooHeavy() {
            MockMultipartFile big = new MockMultipartFile("photo", new byte[(int) PhotoService.MAX_FILE_BYTES + 1]);
            refused("файл больше 5 МБ. Выберите файл поменьше.", () -> service.store(ITEM_ID, big));
            verify(photoRepository, never()).save(any(ItemPhoto.class));
        }

        /**
         * Файл, который не удалось прочитать, объясняется сообщением.
         *
         * @throws IOException если при настройке файла-заглушки возникла ошибка ввода-вывода
         */
        @Test
        @DisplayName("файл, который не удалось прочитать, объясняется сообщением")
        void unreadable() throws IOException {
            MultipartFile broken = mock(MultipartFile.class);
            when(broken.isEmpty()).thenReturn(false);
            when(broken.getSize()).thenReturn(10L);
            when(broken.getBytes()).thenThrow(new IOException("диск"));
            refused("Не удалось прочитать файл с фото, возможно, он поврежден", () -> service.store(ITEM_ID, broken));
        }

        /**
         * Новое фото сохраняется в JPEG.
         *
         * @throws IOException если тестовую картинку не удалось закодировать или прочитать
         */
        @Test
        @DisplayName("новое фото сохраняется в JPEG")
        void stored() throws IOException {
            when(photoRepository.findByItemId(ITEM_ID)).thenReturn(Optional.empty());
            assertTrue(service.store(ITEM_ID, photo("ski.png", png(1200, 400))));

            ArgumentCaptor<ItemPhoto> captor = ArgumentCaptor.forClass(ItemPhoto.class);
            verify(photoRepository).save(captor.capture());
            assertEquals(ITEM_ID, captor.getValue().getItemId());
            assertEquals("image/jpeg", captor.getValue().getContentType());
            BufferedImage image = decode(captor.getValue().getData());
            assertEquals(900, image.getWidth());
            assertEquals(300, image.getHeight());
        }

        /**
         * Повторная загрузка заменяет прежнее фото.
         *
         * @throws IOException если тестовую картинку не удалось закодировать или прочитать
         */
        @Test
        @DisplayName("повторная загрузка заменяет прежнее фото")
        void replaced() throws IOException {
            ItemPhoto existing = new ItemPhoto();
            existing.setItemId(ITEM_ID);
            existing.setData(new byte[]{1, 2, 3});
            when(photoRepository.findByItemId(ITEM_ID)).thenReturn(Optional.of(existing));

            assertTrue(service.store(ITEM_ID, photo("ski.png", png(20, 20))));
            verify(photoRepository).save(existing);
            assertEquals("image/jpeg", existing.getContentType());
            assertEquals(20, decode(existing.getData()).getWidth());
        }

        /**
         * Ошибка в файле не мешает сохранить инвентарь: текст уходит на страницу.
         *
         * @throws IOException если при подготовке текстового файла возникла ошибка ввода-вывода
         */
        @Test
        @DisplayName("ошибка в файле не мешает сохранить инвентарь: текст уходит на страницу")
        void quietly() throws IOException {
            assertFalse(service.storeQuietly(ITEM_ID, photo("notes.txt", "текст".getBytes()), redirectAttributes));
            verify(redirectAttributes).addFlashAttribute("error",
                    "Фото не загружено: Фото должно быть в формате JPEG, PNG или GIF");
        }

        /**
         * При ошибке в файле, который не прочитался, сообщение тоже показывается.
         *
         * @throws IOException если при настройке файла-заглушки возникла ошибка ввода-вывода
         */
        @Test
        @DisplayName("при ошибке в файле, который не прочитался, сообщение тоже показывается")
        void quietlyUnreadable() throws IOException {
            MultipartFile broken = mock(MultipartFile.class);
            when(broken.isEmpty()).thenReturn(false);
            when(broken.getBytes()).thenThrow(new IOException("диск"));
            service.storeQuietly(ITEM_ID, broken, redirectAttributes);
            verify(redirectAttributes).addFlashAttribute("error",
                    "Фото не загружено: Не удалось прочитать файл с фото, возможно, он поврежден");
        }

        /**
         * Удачная загрузка проходит без сообщения об ошибке.
         *
         * @throws IOException если тестовую картинку не удалось закодировать или прочитать
         */
        @Test
        @DisplayName("удачная загрузка проходит без сообщения об ошибке")
        void quietlyStored() throws IOException {
            when(photoRepository.findByItemId(ITEM_ID)).thenReturn(Optional.empty());
            assertTrue(service.storeQuietly(ITEM_ID, photo("ski.png", png(20, 20)), redirectAttributes));
            verify(redirectAttributes, never()).addFlashAttribute(anyString(), any());
        }
    }

    /** Группа тестов «чтение и удаление». */
    @Nested
    @DisplayName("чтение и удаление")
    class Reading {

        /** Единицы без фото не ищутся в базе. */
        @Test
        @DisplayName("единицы без фото не ищутся в базе")
        void noIds() {
            assertTrue(service.photoIds(List.of()).isEmpty());
            verify(photoRepository, never()).findByItemIdIn(any());
        }

        /** Номера единиц с фото собираются в множество. */
        @Test
        @DisplayName("номера единиц с фото собираются в множество")
        void ids() {
            ItemPhoto first = new ItemPhoto();
            first.setItemId(ITEM_ID);
            ItemPhoto second = new ItemPhoto();
            second.setItemId(8L);
            when(photoRepository.findByItemIdIn(List.of(ITEM_ID, 8L, 9L))).thenReturn(List.of(first, second));

            assertEquals(Set.of(ITEM_ID, 8L), service.photoIds(List.of(ITEM_ID, 8L, 9L)));
        }

        /** Фото единицы находится по ее номеру. */
        @Test
        @DisplayName("фото единицы находится по ее номеру")
        void get() {
            ItemPhoto photo = new ItemPhoto();
            when(photoRepository.findByItemId(ITEM_ID)).thenReturn(Optional.of(photo));
            assertSame(photo, service.get(ITEM_ID).orElseThrow());
            assertTrue(service.get(99L).isEmpty());
        }
        /** Фото удаляется; если его не было, ничего не происходит. */
        @Test
        @DisplayName("фото удаляется; если его не было, ничего не происходит")
        void delete() {
            assertFalse(service.delete(ITEM_ID));
            verify(photoRepository, never()).deleteByItemId(any());

            when(photoRepository.existsByItemId(ITEM_ID)).thenReturn(true);
            assertTrue(service.delete(ITEM_ID));
            verify(photoRepository).deleteByItemId(ITEM_ID);
        }

        /** Поля фото доступны для шаблона и хранилища. */
        @Test
        @DisplayName("поля фото доступны для шаблона и хранилища")
        void fields() {
            ItemPhoto photo = new ItemPhoto();
            photo.setItemId(9L);
            photo.setData(new byte[]{4, 5});
            photo.setContentType("image/jpeg");
            assertEquals(9L, photo.getItemId());
            assertArrayEquals(new byte[]{4, 5}, photo.getData());
            assertEquals("image/jpeg", photo.getContentType());
        }

        /** Размер сохраняемой картинки ограничен 900 пикселями, файл — 5 МБ. */
        @Test
        @DisplayName("размер сохраняемой картинки ограничен 900 пикселями, файл — 5 МБ")
        void limits() {
            assertEquals(900, PhotoService.MAX_DIMENSION);
            assertEquals(5L * 1024 * 1024, PhotoService.MAX_FILE_BYTES);
            assertEquals(6000, ReflectionTestUtils.getField(PhotoService.class, "MAX_SOURCE_DIMENSION"));
        }
    }

    /** Фотография без данных не считается загруженной. */
    @Test
    @DisplayName("фотография без данных не считается загруженной")
    void emptyPhoto() {
        ItemPhoto photo = new ItemPhoto();
        assertNull(photo.getData());
        assertNull(photo.getItemId());
    }

}
