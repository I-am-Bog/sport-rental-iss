/* Форма пользователя на странице «Пользователи»: под выбранной ролью показывается одно
   из двух полей — «Карточка клиента» для роли «Клиент» или «ФИО» для сотрудника
   и администратора. Скрытое поле отключается, чтобы оно не отправлялось с формой. */

(function () {
    function sync(form) {
        var role = form.querySelector('#roleName');
        if (!role) {
            return;
        }
        var client = role.value === 'CLIENT';
        var customer = form.querySelector('#field-customer');
        var name = form.querySelector('#field-fullname');
        if (customer) {
            customer.classList.toggle('d-none', !client);
            customer.querySelector('select').disabled = !client;
        }
        if (name) {
            name.classList.toggle('d-none', client);
            name.querySelector('input').disabled = client;
        }
    }

    document.addEventListener('DOMContentLoaded', function () {
        var form = document.querySelector('#user-form');
        if (!form) {
            return;
        }
        var role = form.querySelector('#roleName');
        if (role) {
            role.addEventListener('change', function () {
                sync(form);
            });
        }
        sync(form);
    });
})();
