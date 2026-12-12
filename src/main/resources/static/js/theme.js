/* Переключение светлой и темной темы. Выбор сохраняется в локальном хранилище браузера
   и применяется атрибутом data-bs-theme на корневом элементе страницы — его понимает
   Bootstrap 5.3 и таблица стилей проекта. Кнопка со значком солнца или луны стоит
   справа вверху на каждой странице (фрагмент fragments/header :: nav). */

(function () {
    var KEY = 'theme';

    function current() {
        return document.documentElement.getAttribute('data-bs-theme') === 'dark' ? 'dark' : 'light';
    }

    function apply(theme) {
        document.documentElement.setAttribute('data-bs-theme', theme);
        try {
            localStorage.setItem(KEY, theme);
        } catch (e) {
            // хранилище недоступно — тема действует до конца сеанса
        }
        var dark = theme === 'dark';
        document.querySelectorAll('.theme-toggle').forEach(function (button) {
            button.setAttribute('aria-pressed', dark ? 'true' : 'false');
            button.setAttribute('aria-label', dark ? 'Включить светлую тему' : 'Включить темную тему');
            button.setAttribute('title', dark ? 'Светлая тема' : 'Темная тема');
        });
    }

    document.addEventListener('DOMContentLoaded', function () {
        document.querySelectorAll('.theme-toggle').forEach(function (button) {
            button.addEventListener('click', function () {
                apply(current() === 'dark' ? 'light' : 'dark');
            });
        });
        apply(current());
    });
})();
