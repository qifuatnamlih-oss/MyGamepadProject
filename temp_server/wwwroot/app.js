const buttonGrid = document.getElementById('buttonGrid');
const configRows = document.getElementById('configRows');
const status = document.getElementById('status');
const saveConfig = document.getElementById('saveConfig');
const resetConfig = document.getElementById('resetConfig');

let config = null;

async function fetchConfig() {
    const response = await fetch('/api/config');
    if (!response.ok) {
        status.textContent = 'Gagal memuat konfigurasi.';
        return;
    }
    config = await response.json();
    renderButtons();
    renderConfig();
    status.textContent = 'Siap digunakan.';
}

function renderButtons() {
    buttonGrid.innerHTML = '';
    config.buttons.forEach(button => {
        const element = document.createElement('button');
        element.className = 'gamepad-button';
        element.textContent = button.label;
        element.dataset.id = button.id;
        element.addEventListener('touchstart', () => sendInput(button.id, 'down'));
        element.addEventListener('touchend', () => sendInput(button.id, 'up'));
        element.addEventListener('mousedown', () => sendInput(button.id, 'down'));
        element.addEventListener('mouseup', () => sendInput(button.id, 'up'));
        element.addEventListener('mouseleave', () => sendInput(button.id, 'up'));
        buttonGrid.appendChild(element);
    });
}

function renderConfig() {
    configRows.innerHTML = '';
    config.buttons.forEach(button => {
        const row = document.createElement('div');
        row.className = 'config-row';

        const idLabel = document.createElement('span');
        idLabel.textContent = button.id;
        idLabel.style.color = '#ccc';

        const labelInput = document.createElement('input');
        labelInput.value = button.label;
        labelInput.dataset.id = button.id;
        labelInput.placeholder = 'Label tombol';

        const actionSelect = document.createElement('select');
        actionSelect.dataset.id = button.id;
        config.availableActions.forEach(action => {
            const option = document.createElement('option');
            option.value = action;
            option.textContent = action;
            option.selected = action === button.action;
            actionSelect.appendChild(option);
        });

        row.appendChild(idLabel);
        row.appendChild(labelInput);
        row.appendChild(actionSelect);
        configRows.appendChild(row);
    });
}

async function sendInput(buttonId, action) {
    await fetch('/api/input', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ buttonId, action })
    });
}

async function save() {
    const updatedButtons = Array.from(configRows.querySelectorAll('.config-row')).map(row => {
        const id = row.querySelector('input').dataset.id;
        const label = row.querySelector('input').value;
        const action = row.querySelector('select').value;
        return { id, label, action };
    });

    const response = await fetch('/api/config', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ buttons: updatedButtons })
    });
    if (!response.ok) {
        status.textContent = 'Gagal menyimpan konfigurasi.';
        return;
    }

    config = await response.json();
    renderButtons();
    status.textContent = 'Konfigurasi berhasil disimpan.';
}

function resetDefault() {
    fetchConfig();
}

saveConfig.addEventListener('click', save);
resetConfig.addEventListener('click', resetDefault);

window.addEventListener('load', fetchConfig);
