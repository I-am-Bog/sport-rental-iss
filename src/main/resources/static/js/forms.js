/* Общие правила форм проекта.
   1. Поля класса letters-only (ФИО): в поле можно ввести только буквы, пробелы и дефисы.
      Буквы — любые, в том числе русские; цифры и знаки при вводе и вставке отбрасываются.
      Сервер проверяет то же правило (аннотация LettersOnly), поэтому обход скрипта не пройдет.
   2. Защита от двойного нажатия: кнопка класса guard-submit блокируется после отправки
      формы, пока не откроется следующая страница, поэтому повторное нажатие не создает
      вторую аренду или платеж. На сервере выдача и прием дополнительно защищены блокировкой
      записи аренды (RentalService), так что даже два одновременных запроса не задваивают платежи.
   3. Поле файла с фото: размер файла проверяется до отправки, чтобы не грузить слишком
      большой файл на сервер. */

(function () {
    var ALLOWED_NAME = /[^\p{L}\s\-]/gu;

    function initLettersOnly() {
        document.querySelectorAll('.letters-only').forEach(function (input) {
            var filter = function () {
                var cleaned = input.value.replace(ALLOWED_NAME, '');
                if (cleaned !== input.value) {
                    var caret = input.selectionStart - (input.value.length - cleaned.length);
                    input.value = cleaned;
                    if (input.selectionStart != null) {
                        input.setSelectionRange(Math.max(caret, 0), Math.max(caret, 0));
                    }
                }
            };
            input.addEventListener('input', filter);
            input.addEventListener('change', filter);
        });
    }

    function initGuard() {
        document.addEventListener('submit', function (event) {
            var submitter = event.submitter || event.target.querySelector('.guard-submit');
            if (submitter && submitter.classList && submitter.classList.contains('guard-submit')) {
                submitter.disabled = true;
                submitter.classList.add('is-waiting');
            }
        }, true);
        // при возврате к форме кнопкой «Назад» страницы берется из кэша — кнопка снова доступна
        window.addEventListener('pageshow', function () {
            document.querySelectorAll('.guard-submit[disabled]').forEach(function (button) {
                button.disabled = false;
                button.classList.remove('is-waiting');
            });
        });
    }

    function initPhotoLimit() {
        document.querySelectorAll('input[type=file][data-max]').forEach(function (input) {
            input.addEventListener('change', function () {
                var limit = Number(input.getAttribute('data-max'));
                var file = input.files && input.files[0];
                if (file && limit > 0 && file.size > limit) {
                    alert('Фото не должно быть больше ' + Math.round(limit / (1024 * 1024)) + ' МБ. Выберите файл поменьше.');
                    input.value = '';
                }
            });
        });
    }

    document.addEventListener('DOMContentLoaded', function () {
        initLettersOnly();
        initGuard();
        initPhotoLimit();
    });
})();
