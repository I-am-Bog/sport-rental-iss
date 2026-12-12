package com.sportrental.service;

import com.sportrental.exception.OperationNotAllowedException;
import com.sportrental.model.ItemPhoto;
import com.sportrental.repository.ItemPhotoRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Фотографии единиц инвентаря для плиточного вида каталога. Принимаются файлы JPEG, PNG и GIF,
 * формат определяется по содержимому файла, а не по расширению. Картинка уменьшается до
 * 900 пикселей по большей стороне, сохраняется как JPEG и хранится в базе. Загрузить и удалить
 * фото может сотрудник, просматривают все вошедшие в систему.
 */
@Service
public class PhotoService {

    /** Максимальный размер загружаемого файла. */
    public static final long MAX_FILE_BYTES = 5L * 1024 * 1024;

    /** Большая сторона сохраняемой картинки в пикселях. */
    public static final int MAX_DIMENSION = 900;

    /** Защита от декомпрессионной бомбы: исходная картинка большего размера не читается. */
    private static final int MAX_SOURCE_DIMENSION = 6000;

    /** Допустимые форматы в нижнем регистре, как их возвращает читатель картинки (jpeg, png, gif). */
    private static final List<String> FORMATS = List.of("jpeg", "png", "gif");

    private final ItemPhotoRepository photoRepository;

    /**
     * Создает службу фото инвентаря.
     *
     * @param photoRepository хранилище фото инвентаря
     */
    public PhotoService(ItemPhotoRepository photoRepository) {
        this.photoRepository = photoRepository;
    }

    /**
     * Идентификаторы единиц из списка, у которых есть фото: шаблон подставляет картинку только им.
     *
     * @param itemIds идентификаторы единиц инвентаря, показанных на странице каталога
     * @return идентификаторы тех единиц из списка, у которых есть фото; пустое множество, если список пуст или фото
     *          нет ни у одной единицы
     */
    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public Set<Long> photoIds(List<Long> itemIds) {
        Set<Long> ids = new HashSet<>();
        if (!itemIds.isEmpty()) {
            for (ItemPhoto photo : photoRepository.findByItemIdIn(itemIds)) {
                ids.add(photo.getItemId());
            }
        }
        return ids;
    }

    /**
     * Находит фото единицы инвентаря по идентификатору единицы для показа в каталоге. Если у единицы фото нет,
     * возвращается пустой Optional, и контроллер отвечает ошибкой 404.
     *
     * @param itemId идентификатор единицы инвентаря
     * @return фото единицы или Optional.empty, если фото не загружено
     */
    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public Optional<ItemPhoto> get(Long itemId) {
        return photoRepository.findByItemId(itemId);
    }

    /**
     * Сохраняет фото единицы, заменяя прежнее. Возвращает false, только если файл не выбран.
     *
     * @param itemId идентификатор единицы инвентаря, для которой загружается фото
     * @param file загруженный файл картинки JPEG, PNG или GIF; может отсутствовать
     * @return true, если фото сохранено; false, если файл не выбран или пуст
     * @throws OperationNotAllowedException если файл больше 5 МБ, не является картинкой JPEG, PNG или GIF либо
     *          поврежден и не читается
     */
    @Transactional
    @PreAuthorize("hasRole('STAFF')")
    public boolean store(Long itemId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            return false;
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new OperationNotAllowedException("файл больше 5 МБ. Выберите файл поменьше.");
        }
        byte[] jpeg;
        try {
            jpeg = toJpeg(file.getBytes());
        } catch (IOException ex) {
            throw new OperationNotAllowedException("Не удалось прочитать файл с фото, возможно, он поврежден");
        }
        ItemPhoto photo = photoRepository.findByItemId(itemId).orElseGet(ItemPhoto::new);
        photo.setItemId(itemId);
        photo.setData(jpeg);
        photo.setContentType("image/jpeg");
        photoRepository.save(photo);
        return true;
    }

    /**
     * Удаляет фото единицы. Возвращает false, если фото не было.
     *
     * @param itemId идентификатор единицы инвентаря
     * @return true, если фото удалено; false, если у единицы не было фото
     */
    @Transactional
    @PreAuthorize("hasRole('STAFF')")
    public boolean delete(Long itemId) {
        if (!photoRepository.existsByItemId(itemId)) {
            return false;
        }
        photoRepository.deleteByItemId(itemId);
        return true;
    }

    /**
     * Сохраняет фото, если файл выбран. Ошибка в файле (формат, размер) не мешает сохранить
     * данные единицы: ее текст добавляется в flash-атрибут error и показывается на странице
     * каталога рядом с сообщением о сохранении. Возвращает true, только когда фото сохранилось.
     *
     * @param itemId идентификатор единицы инвентаря, для которой загружается фото
     * @param file загруженный файл картинки; может отсутствовать, тогда ничего не сохраняется
     * @param redirectAttributes атрибуты перенаправления, в них добавляется flash-сообщение error с текстом ошибки
     * @return true, если фото сохранилось; false, если файл не выбран или не прошел проверку
     */
    @Transactional
    @PreAuthorize("hasRole('STAFF')")
    public boolean storeQuietly(Long itemId, MultipartFile file, RedirectAttributes redirectAttributes) {
        try {
            return store(itemId, file);
        } catch (OperationNotAllowedException ex) {
            redirectAttributes.addFlashAttribute("error", "Фото не загружено: " + ex.getMessage());
            return false;
        }
    }

    /**
     * Приводит картинку к JPEG: проверяет формат по содержимому, читает размеры из заголовка,
     * при необходимости уменьшает и рисует на белом фоне, чтобы прозрачность PNG не стала черной.
     *
     * @param source содержимое загруженного файла картинки
     * @return картинка в формате JPEG, уменьшенная до 900 пикселей по большей стороне
     * @throws IOException если файл картинки не удалось прочитать или перекодировать
     * @throws OperationNotAllowedException если формат файла не JPEG, PNG или GIF, картинка больше 6000 пикселей по
     *          стороне или не читается
     */
    static byte[] toJpeg(byte[] source) throws IOException {
        String format = null;
        int width = 0;
        int height = 0;
        try (MemoryCacheImageInputStream input = new MemoryCacheImageInputStream(new java.io.ByteArrayInputStream(source))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (readers.hasNext()) {
                ImageReader reader = readers.next();
                try {
                    // без источника читатель не знает, откуда брать заголовок файла
                    reader.setInput(input, true, true);
                    format = reader.getFormatName();
                    width = reader.getWidth(0);
                    height = reader.getHeight(0);
                } finally {
                    reader.dispose();
                }
            }
        }
        if (format == null || !FORMATS.contains(format.toLowerCase(Locale.ROOT))) {
            throw new OperationNotAllowedException("Фото должно быть в формате JPEG, PNG или GIF");
        }
        if (width <= 0 || height <= 0 || width > MAX_SOURCE_DIMENSION || height > MAX_SOURCE_DIMENSION) {
            throw new OperationNotAllowedException("Слишком большая картинка: до " + MAX_SOURCE_DIMENSION + " пикселей по стороне");
        }
        BufferedImage image = ImageIO.read(new java.io.ByteArrayInputStream(source));
        if (image == null) {
            throw new OperationNotAllowedException("Не удалось прочитать файл с фото, возможно, он поврежден");
        }
        int maxSide = Math.max(width, height);
        if (maxSide > MAX_DIMENSION) {
            image = resize(image,
                    Math.max(1, Math.round((float) width * MAX_DIMENSION / maxSide)),
                    Math.max(1, Math.round((float) height * MAX_DIMENSION / maxSide)));
        }
        return jpeg(image);
    }

    /**
     * Уменьшает картинку до заданных размеров: создается новая непрозрачная картинка, и исходная копируется на нее с
     * билинейной интерполяцией.
     *
     * @param source исходная картинка, которая уменьшается
     * @param width ширина новой картинки в пикселях
     * @param height высота новой картинки в пикселях
     * @return новая картинка заданной ширины и высоты с уменьшенной копией исходной
     */
    private static BufferedImage resize(BufferedImage source, int width, int height) {
        BufferedImage target = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }

    /**
     * Сохраняет картинку в формате JPEG с качеством 85 процентов: перед записью она переносится на белый фон, чтобы
     * прозрачные места PNG не стали черными.
     *
     * @param image картинка, которая кодируется в JPEG
     * @return содержимое файла JPEG
     * @throws IOException если картинку не удалось закодировать в JPEG
     */
    private static byte[] jpeg(BufferedImage image) throws IOException {
        BufferedImage canvas = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = canvas.createGraphics();
        try {
            graphics.setColor(java.awt.Color.WHITE);
            graphics.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());
            graphics.drawImage(image, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam params = writer.getDefaultWriteParam();
        params.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        params.setCompressionQuality(0.85f);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream output = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(output);
            writer.write(null, new IIOImage(canvas, null, null), params);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

}
