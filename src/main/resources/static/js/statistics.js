/* Строит столбчатую диаграмму популярных категорий на странице статистики.
   Данные берутся из таблицы с id category-table на той же странице: название категории —
   первая ячейка строки, число аренд — атрибут data-value второй ячейки. Поэтому страница
   работает и без скрипта: числа остаются видны в таблице.
   Диаграмму рисует Chart.js. Если библиотека не загрузилась или не смогла построить график,
   те же столбцы рисуются средствами CSS (drawFallback), поэтому диаграмма видна всегда. */

document.addEventListener('DOMContentLoaded', function () {
    var canvas = document.getElementById('category-chart');
    var table = document.getElementById('category-table');
    if (!canvas || !table) {
        return;
    }

    var labels = [];
    var values = [];
    var rows = table.tBodies[0].rows;
    for (var i = 0; i < rows.length; i++) {
        var cells = rows[i].cells;
        var rawValue = cells.length > 1 ? cells[1].getAttribute('data-value') : null;
        if (rawValue === null) {
            continue;
        }
        labels.push(cells[0].textContent.trim());
        values.push(Number(rawValue));
    }

    if (labels.length === 0) {
        canvas.parentNode.classList.add('d-none');
        return;
    }

    var chart = null;
    if (typeof Chart !== 'undefined') {
        try {
            chart = new Chart(canvas, {
                type: 'bar',
                data: {
                    labels: labels,
                    datasets: [{
                        label: 'Число аренд',
                        data: values,
                        backgroundColor: 'rgba(31, 111, 67, 0.75)',
                        borderColor: 'rgba(24, 86, 52, 1)',
                        borderWidth: 1,
                        maxBarThickness: 70
                    }]
                },
                options: {
                    responsive: true,
                    maintainAspectRatio: false,
                    plugins: {
                        legend: {display: false},
                        title: {
                            display: true,
                            text: 'Аренды по категориям инвентаря за выбранный период',
                            font: {size: 16}
                        }
                    },
                    scales: {
                        y: {
                            beginAtZero: true,
                            ticks: {precision: 0},
                            title: {display: true, text: 'Аренд'}
                        },
                        x: {
                            title: {display: true, text: 'Категория'}
                        }
                    }
                }
            });
        } catch (e) {
            chart = null;
        }
    }
    if (!chart) {
        drawFallback(canvas.parentNode, labels, values);
    }
});

/* Резервная диаграмма из CSS: строка на категорию — название, полоса длиной пропорционально
   числу аренд и само число. Заменяет canvas в том же блоке. */
function drawFallback(box, labels, values) {
    var max = Math.max.apply(null, values) || 1;
    box.innerHTML = '';
    var wrap = document.createElement('div');
    wrap.className = 'chart-fallback';
    wrap.setAttribute('role', 'img');
    wrap.setAttribute('aria-label', 'Столбчатая диаграмма числа аренд по категориям инвентаря');
    var title = document.createElement('div');
    title.className = 'chart-fallback-title';
    title.textContent = 'Аренды по категориям инвентаря за выбранный период';
    wrap.appendChild(title);
    for (var i = 0; i < labels.length; i++) {
        var row = document.createElement('div');
        row.className = 'chart-fallback-row';
        var name = document.createElement('span');
        name.className = 'chart-fallback-label';
        name.textContent = labels[i];
        name.title = labels[i];
        var track = document.createElement('div');
        track.className = 'chart-fallback-track';
        var bar = document.createElement('div');
        bar.className = 'chart-fallback-bar';
        bar.style.width = Math.round(values[i] / max * 100) + '%';
        track.appendChild(bar);
        var value = document.createElement('span');
        value.className = 'chart-fallback-value';
        value.textContent = values[i];
        row.appendChild(name);
        row.appendChild(track);
        row.appendChild(value);
        wrap.appendChild(row);
    }
    box.appendChild(wrap);
}
