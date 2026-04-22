const buttonGrid = document.getElementById('buttonGrid');
const status = document.getElementById('status');

let config = null;
let socket = null;

function connectWebSocket() {
    const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
    // Ambil token dari global variable atau input, jangan hardcode di sini
    const token = window.GAMEPAD_CONFIG?.TOKEN || "default_token";
    socket = new WebSocket(`${protocol}//${window.location.host}/ws?tkn=${token}`);
    
    socket.onopen = () => { console.log("WS Connected"); };
    socket.onclose = () => {
        console.log("WS Disconnected, retrying...");
        setTimeout(connectWebSocket, 2000);
    };
}

connectWebSocket();

// Ganti status segera saat script dimuat
status.textContent = "Script Loaded, mematikan scroll...";

// Fungsi untuk mengambil konfigurasi tombol
async function fetchConfig() {
    try {
        console.log("Mencoba mengambil config...");
        status.textContent = "Mengambil Konfigurasi...";

        const response = await fetch('/api/config?t=' + Date.now());
        if (!response.ok) throw new Error('Respons Server: ' + response.status);

        const data = await response.json();
        console.log("Config diterima:", data);

        // Pastikan kita mendapatkan array buttons
        const buttons = data.buttons || data.Buttons || [];

        if (buttons.length === 0) {
            status.textContent = "Error: Konfigurasi tombol kosong.";
        } else {
            config = { buttons };
            renderButtons();
            status.textContent = "Terhubung. (" + buttons.length + " tombol)";
        }
    } catch (err) {
        console.error("Fetch Error:", err);
        status.textContent = "Gagal: " + err.message;
    }
}

function renderButtons() {
    buttonGrid.innerHTML = '';
    config.buttons.forEach(button => {
        const element = document.createElement('button');
        element.className = 'gamepad-button';
        element.textContent = button.label || button.Label || 'Btn';
        const bid = button.id || button.Id;

        const start = (e) => {
            if (e.cancelable) e.preventDefault();
            sendInput(bid, 'down');
        };
        const end = (e) => {
            if (e.cancelable) e.preventDefault();
            sendInput(bid, 'up');
        };

        element.addEventListener('touchstart', start, {passive: false});
        element.addEventListener('touchend', end, {passive: false});
        element.addEventListener('mousedown', start);
        element.addEventListener('mouseup', end);
        element.addEventListener('mouseleave', end);
        buttonGrid.appendChild(element);
    });
}

async function sendInput(buttonId, action) {
    if (socket && socket.readyState === WebSocket.OPEN) {
        socket.send(JSON.stringify({ t: 'i', id: buttonId, a: action }));
    } else {
        // Fallback ke HTTP jika WS mati
        fetch('/api/input', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ ButtonId: buttonId, Action: action })
        }).catch(e => {});
    }
}

async function sendAxis(axis, value) {
    if (socket && socket.readyState === WebSocket.OPEN) {
        socket.send(JSON.stringify({ t: 'a', ax: axis, v: value }));
    }
}

// --- JOYSTICK LOGIC (DIPERBAIKI) ---
function initJoystick(id, axisX, axisY) {
    const joy = document.getElementById(id);
    const handle = joy.querySelector('.joystick-handle');
    let active = false;
    let rect, centerX, centerY;

    const move = (e) => {
        if (!active) return;
        if (e.cancelable) e.preventDefault();

        const touch = e.touches ? e.touches[0] : e;
        let dx = touch.clientX - centerX;
        let dy = touch.clientY - centerY;
        const dist = Math.sqrt(dx*dx + dy*dy);
        const max = 40;

        if (dist > max) { dx *= max/dist; dy *= max/dist; }

        handle.style.transform = `translate(${dx}px, ${dy}px)`;

        // Kirim data analog
        sendAxis(axisX, dx/max);
        sendAxis(axisY, -dy/max);
    };

    const start = (e) => {
        if (e.cancelable) e.preventDefault();
        active = true;
        rect = joy.getBoundingClientRect();
        centerX = rect.left + rect.width/2;
        centerY = rect.top + rect.height/2;
        joy.style.background = "rgba(74, 144, 226, 0.2)"; // Feedback visual
    };

    const end = (e) => {
        // Jangan panggil preventDefault di sini agar tidak mematikan click event sistem
        active = false;
        handle.style.transform = 'translate(0, 0)';
        joy.style.background = "rgba(255,255,255,0.05)";
        sendAxis(axisX, 0);
        sendAxis(axisY, 0);
    };

    joy.addEventListener('mousedown', start);
    window.addEventListener('mousemove', move);
    window.addEventListener('mouseup', end);

    joy.addEventListener('touchstart', start, {passive: false});
    window.addEventListener('touchmove', move, {passive: false});
    window.addEventListener('touchend', end, {passive: false});
    window.addEventListener('touchcancel', end, {passive: false});
}

// Jalankan inisialisasi
initJoystick('leftJoystick', 'LX', 'LY');
initJoystick('rightJoystick', 'RX', 'RY');

// Panggil fetchConfig langsung (tanpa menunggu window.load jika sudah terlanjur lewat)
if (document.readyState === 'complete') {
    fetchConfig();
} else {
    window.addEventListener('load', fetchConfig);
}
