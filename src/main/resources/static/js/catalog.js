/* Каталог инвентаря: кнопка «Показать ещё» и автоматическая подгрузка при прокрутке
   к концу списка. Следующая порция берется по адресу из data-next блока #catalog-more
   (те же фильтры и сортировка, count на 10 записей больше). Из полученной страницы
   берутся только новые записи — плитки или строки таблицы с атрибутом data-item,
   которых еще нет в списке, — и дописываются к уже показанным, предыдущие остаются на месте. */

(function () {
    var list = null;
    var more = null;
    var loading = false;
    var done = false;

    function load() {
        if (loading || done || !more || !more.getAttribute('data-next')) {
            return;
        }
        loading = true;
        var button = document.getElementById('show-more');
        if (button) {
            button.disabled = true;
            button.textContent = 'Загрузка…';
        }
        fetch(more.getAttribute('data-next'), {
            credentials: 'same-origin',
            headers: {'X-Requested-With': 'XMLHttpRequest'}
        })
            .then(function (response) {
                if (!response.ok) {
                    throw new Error('HTTP ' + response.status);
                }
                return response.text();
            })
            .then(function (html) {
                var page = new DOMParser().parseFromString(html, 'text/html');
                var fresh = page.getElementById('catalog-list');
                var next = page.getElementById('catalog-more');
                if (fresh) {
                    // полученная страница — это тот же список с начала (первая порция в нем повторяется),
                    // поэтому дописываются только записи, которых еще нет
                    var shownIds = new Set(Array.prototype.map.call(list.querySelectorAll('[data-item]'),
                        function (node) { return node.getAttribute('data-item-id'); }));
                    fresh.querySelectorAll('[data-item]').forEach(function (node) {
                        if (!shownIds.has(node.getAttribute('data-item-id'))) {
                            list.appendChild(node);
                        }
                    });
                }
                var shown = document.querySelector('[data-shown]');
                var freshShown = page.querySelector('[data-shown]');
                if (shown && freshShown) {
                    shown.textContent = freshShown.textContent;
                }
                var nextLink = next ? next.getAttribute('data-next') : null;
                if (nextLink) {
                    more.setAttribute('data-next', nextLink);
                } else {
                    // все записи показаны: кнопка убирается, вместо нее — строка «Показаны все единицы»
                    done = true;
                    var parent = more.parentNode;
                    var anchor = more.nextSibling;
                    more.remove();
                    var end = page.getElementById('catalog-end');
                    if (end && parent) {
                        parent.insertBefore(end, anchor);
                    }
                }
            })
            .catch(function () {
                // сеть или сервер недоступны: кнопку можно нажать снова
            })
            .then(function () {
                loading = false;
                if (button && button.parentNode && !done) {
                    button.disabled = false;
                    button.textContent = 'Показать ещё';
                }
            });
    }

    document.addEventListener('DOMContentLoaded', function () {
        list = document.getElementById('catalog-list');
        more = document.getElementById('catalog-more');
        if (!list || !more) {
            return;
        }
        var button = document.getElementById('show-more');
        if (button) {
            button.addEventListener('click', load);
        }
        // когда кнопка «Показать ещё» попадает в поле зрения (пользователь доскроллил до конца
        // списка), следующая порция загружается без нажатия
        if ('IntersectionObserver' in window) {
            var observer = new IntersectionObserver(function (entries) {
                for (var i = 0; i < entries.length; i++) {
                    if (entries[i].isIntersecting) {
                        load();
                    }
                }
            }, {rootMargin: '200px'});
            observer.observe(more);
        }
    });
})();
