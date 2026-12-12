package com.sportrental.testsupport.it;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptException;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Помощник для подготовки базы данных в тестах: выполняет скрипты схемы и демо-данных,
 * очищает таблицы и читает из них строки. Работает через отдельное JDBC-подключение,
 * поэтому пригоден и там, где контекста Spring еще нет, и для проверки того,
 * что тест записал в базу действительно что-то зафиксировал.
 */
public final class Database {

    /** Момент «сейчас», на котором остановлены часы приложения в интеграционных тестах. */
    public static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 10, 10, 0);

    /** Все таблицы схемы в порядке, пригодном для очистки одним оператором. */
    private static final String ALL_TABLES =
            "payments, rentals, item_photos, inventory_items, tariffs, categories, users, customers, roles";

    /** Выражение из demo-data.sql, от которого отсчитаны сроки аренд. */
    private static final String DEMO_CLOCK = "date_trunc('hour', CURRENT_TIMESTAMP)";

    private static final DateTimeFormatter SQL_TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final Connection connection;

    /**
     * Создает помощника на готовом подключении к тестовой базе. Подключение открывает статический метод open, другого
     * способа создать помощника нет.
     *
     * @param connection отдельное подключение к тестовой базе, через которое помощник работает
     */
    private Database(Connection connection) {
        this.connection = connection;
    }

    /**
     * Открывает помощника по адресу, который выбрал {@link TestDatabase}.
     *
     * @return помощник с новым отдельным подключением к тестовой базе
     * @throws SQLException не удалось подключиться к базе по адресу из TestDatabase
     */
    public static Database open() throws SQLException {
        return new Database(DriverManager.getConnection(TestDatabase.url(), TestDatabase.user(), TestDatabase.password()));
    }

    /**
     * Закрывает подключение.
     *
     * @throws SQLException не удалось закрыть подключение
     */
    public void close() throws SQLException {
        connection.close();
    }

    /** Создает таблицы, ограничения и индексы скриптом schema.sql (скрипт можно выполнять повторно). */
    public void schema() {
        script("schema.sql");
    }

    /**
     * Выполняет скрипт из ресурсов приложения без изменений.
     *
     * @param name имя файла скрипта в ресурсах приложения, например schema.sql
     */
    public void script(String name) {
        run(new EncodedResource(new ClassPathResource(name), StandardCharsets.UTF_8));
    }

    /** Удаляет все строки из всех таблиц и сбрасывает счетчики идентификаторов. */
    public void wipe() {
        update("TRUNCATE TABLE " + ALL_TABLES + " RESTART IDENTITY CASCADE");
    }

    /** Удаляет все таблицы: следующий запуск приложения создает их заново скриптом schema.sql. */
    public void dropSchema() {
        update("DROP TABLE IF EXISTS " + ALL_TABLES + " CASCADE");
    }

    /**
     * Число таблиц в основной схеме базы.
     *
     * @return число таблиц в схеме: девять после schema() и ноль после dropSchema()
     */
    public long tableCount() {
        return (long) scalar("SELECT count(*) FROM information_schema.tables WHERE table_schema = current_schema()");
    }

    /**
     * Загружает демо-данные приложения (data.sql и demo-data.sql) так, чтобы их сроки
     * совпадали с часами приложения: вместо начала текущего часа базы берется {@link #NOW}.
     * После загрузки демо-данные получаются ровно такими, как будто приложение запустили
     * в момент NOW, поэтому сроки аренд и платежей известны тестам заранее.
     */
    public void demoData() {
        wipe();
        script("data.sql");
        String demo;
        try {
            demo = new String(new ClassPathResource("demo-data.sql")
                    .getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Не удалось прочитать demo-data.sql", e);
        }
        if (!demo.contains(DEMO_CLOCK)) {
            throw new IllegalStateException(
                    "В demo-data.sql не найдено выражение \"" + DEMO_CLOCK + "\": обновите Database.DEMO_CLOCK");
        }
        String fixed = demo.replace(DEMO_CLOCK, "timestamp '" + SQL_TIMESTAMP.format(NOW) + "'");
        run(new EncodedResource(new ByteArrayResource(fixed.getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8));
    }

    /**
     * Выполняет SQL-скрипт целиком, а ошибку выполнения оборачивает в IllegalStateException с именем скрипта.
     *
     * @param script скрипт с ресурсом и кодировкой
     */
    private void run(EncodedResource script) {
        try {
            ScriptUtils.executeSqlScript(connection, script);
        } catch (ScriptException e) {
            throw new IllegalStateException("Не удалось выполнить скрипт " + script.getResource(), e);
        }
    }

    /**
     * Число строк в таблице.
     *
     * @param table имя таблицы, например rentals
     * @return число строк в таблице
     */
    public int count(String table) {
        return (int) (long) scalar("SELECT count(*) FROM " + table);
    }

    /**
     * Читает единственное значение первого столбца первой строки; если строк нет — null.
     *
     * @param sql текст запроса с вопросами вместо значений
     * @param args значения для вопросов запроса, по порядку
     * @return значение первого столбца в типе JDBC, какой вернул драйвер: Long у count, BigDecimal у денежных сумм
     */
    public Object scalar(String sql, Object... args) {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, args);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? rows.getObject(1) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Запрос не выполнен: " + sql, e);
        }
    }

    /**
     * Читает строку запроса как массив значений; если строк нет — null.
     *
     * @param sql текст запроса с вопросами вместо значений
     * @param args значения для вопросов запроса, по порядку
     * @return значения первой строки по порядку столбцов
     */
    public Object[] row(String sql, Object... args) {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, args);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return null;
                }
                ResultSetMetaData meta = rows.getMetaData();
                Object[] values = new Object[meta.getColumnCount()];
                for (int i = 0; i < values.length; i++) {
                    values[i] = rows.getObject(i + 1);
                }
                return values;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Запрос не выполнен: " + sql, e);
        }
    }

    /**
     * Выполняет оператор изменения данных и возвращает число затронутых строк.
     *
     * @param sql текст оператора INSERT, UPDATE или DELETE с вопросами вместо значений
     * @param args значения для вопросов оператора, по порядку
     * @return число добавленных, измененных или удаленных строк
     */
    public int update(String sql, Object... args) {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, args);
            return statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Оператор не выполнен: " + sql, e);
        }
    }

    /**
     * Выполняет один оператор без параметров.
     *
     * @param sql текст одного оператора SQL, например TRUNCATE TABLE
     */
    public void execute(String sql) {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException("Оператор не выполнен: " + sql, e);
        }
    }

    /**
     * Значения привязываются с типом, который ожидает PostgreSQL: время и числа не проходят как строки.
     *
     * @param statement подготовленный оператор, к которому привязываются значения
     * @param args значения для вопросов оператора, по порядку
     * @throws SQLException если драйвер не смог привязать значение к параметру оператора
     */
    private static void bind(PreparedStatement statement, Object[] args) throws SQLException {
        for (int i = 0; i < args.length; i++) {
            Object value = args[i];
            if (value instanceof LocalDateTime moment) {
                statement.setTimestamp(i + 1, Timestamp.valueOf(moment));
            } else if (value instanceof BigDecimal number) {
                statement.setBigDecimal(i + 1, number);
            } else if (value instanceof Long number) {
                statement.setLong(i + 1, number);
            } else if (value instanceof Integer number) {
                statement.setInt(i + 1, number);
            } else {
                statement.setObject(i + 1, value);
            }
        }
    }

}
