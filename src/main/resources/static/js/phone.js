/* Поле телефона с маской: цифры номера автоматически раскладываются по образцу
   +7 900 123-45-67 (пробелы и дефисы проставляются сами), при удалении удаются только
   цифры — разделители перескакиваются. Знак + в начале сохраняется, если он был.
   Подключается на страницах с полем класса phone-input. */

(function () {
    var GROUPS = [1, 3, 3, 2, 2];

    function digits(text) {
        return text.replace(/\D/g, '');
    }

    function format(text) {
        var plus = text.charAt(0) === '+' ? '+' : '';
        var d = digits(text);
        if (!d) {
            return plus;
        }
        var parts = [];
        var pos = 0;
        for (var i = 0; i < GROUPS.length && pos < d.length; i++) {
            parts.push(d.substr(pos, GROUPS[i]));
            pos += GROUPS[i];
        }
        if (pos < d.length) {
            parts.push(d.substr(pos));
        }
        var result = parts[0];
        for (var j = 1; j < parts.length; j++) {
            result += (j <= 2 ? ' ' : '-') + parts[j];
        }
        return plus + result;
    }

    /* Позиция курсора сразу после count-й цифры (знак + цифрой не считается). */
    function caretAfterDigits(value, count) {
        var seen = 0;
        for (var i = 0; i < value.length; i++) {
            if (/\d/.test(value.charAt(i))) {
                seen++;
                if (seen === count) {
                    return i + 1;
                }
            }
        }
        return value.length;
    }

    function refresh(input, text, digitsBeforeCaret) {
        input.value = format(text);
        if (digitsBeforeCaret != null) {
            var position = caretAfterDigits(input.value, digitsBeforeCaret);
            input.setSelectionRange(position, position);
        }
    }

    document.addEventListener('DOMContentLoaded', function () {
        document.querySelectorAll('.phone-input').forEach(function (input) {
            // значение из базы или после ошибки заполнения показывается в той же маске
            if (input.value) {
                input.value = format(input.value);
            }

            // ввод и вставка: цифры сохраняются, разделители расставляются по маске,
            // курсор остается после того же числа цифр, что и до форматирования
            input.addEventListener('input', function () {
                var before = digits(input.value.slice(0, input.selectionStart)).length;
                refresh(input, input.value, before);
            });

            input.addEventListener('keydown', function (event) {
                var value = input.value;
                var caret = input.selectionStart;
                var end = input.selectionEnd;
                // выделенный фрагмент удаляет сам браузер, маска восстанавливается после события input
                if (caret !== end) {
                    return;
                }
                if (event.key === 'Backspace' && caret > 0 && !/\d/.test(value.charAt(caret - 1))) {
                    // перед курсором разделитель: убираются разделители и одна цифра перед ними
                    event.preventDefault();
                    var head = value.slice(0, caret).replace(/\D+$/, '');
                    if (head.length > 0) {
                        head = head.slice(0, -1);
                    }
                    refresh(input, head + value.slice(caret), digits(head).length);
                    return;
                }
                if (event.key === 'Delete' && caret < value.length && !/\d/.test(value.charAt(caret))) {
                    // за курсором разделитель: убираются разделители и одна цифра после них
                    event.preventDefault();
                    var tail = value.slice(caret).replace(/^\D+/, '').slice(1);
                    var headKept = value.slice(0, caret);
                    var count = digits(headKept).length;
                    input.value = format(headKept + tail);
                    var position = caretAfterDigits(input.value, count);
                    input.setSelectionRange(position, position);
                }
            });
        });
    });
})();
