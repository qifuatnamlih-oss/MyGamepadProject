const buttonGrid = document.getElementById('buttonGrid');
const status = document.getElementById('status');

let config = null;
let socket = null;

function connectWebSocket() {
    const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
    const token = "MySecretGamepad123"; 
    socket = new WebSocket(`${protocol}//${window.location.host}/ws?tkn=${token}`);
    
    socket.onopen = () => { console.log("WS Connected"); };
    socket.onclose = () => {
        setTimeout(connectWebSocket, 2000);
    };
}

// Ganti status segera saat script dimuat
status.textContent = "ROG SYSTEM BOOTING: Core Stabilized...";

connectWebSocket();

// Fungsi untuk mengambil konfigurasi tombol
async function fetchConfig() {
    try {
        console.log("Mencoba mengambil config...");
        status.textContent = "ESTABLISHING NEURAL LINK...";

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
            status.textContent = "ROG CONNECTED // SYSTEM-CRITICAL READY [" + buttons.length + " CHANNELS]";
        }
    } catch (err) {
        console.error("Fetch Error:", err);
        status.textContent = "LINK TERMINATED: " + err.message;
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
    if (!buttonId) return;
    if (socket && socket.readyState === WebSocket.OPEN) {
        socket.send(JSON.stringify({ t: 'i', id: buttonId, a: action }));
        return;
    }
    // Fallback ke HTTP jika WS belum siap
    fetch('/api/input', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ ButtonId: buttonId, Action: action })
    }).catch(e => console.error("SendInput Error", e));
}

async function sendAxis(axis, value) {
    if (socket && socket.readyState === WebSocket.OPEN) {
        socket.send(JSON.stringify({ t: 'a', ax: axis, v: value }));
        return;
    }
    fetch('/api/axis', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ Axis: axis, Value: value })
    }).catch(e => {});
}

// --- JOYSTICK LOGIC (DIPERBAIKI) ---
function initJoystick(id, axisX, axisY) {
    const joy = document.getElementById(id);
    const handle = joy.querySelector('.joystick-handle');
    let active = false;
    let touchId = null;
    let rect, centerX, centerY;
    let lastX = 0, lastY = 0;

    const move = (e) => {
        if (!active) return;

        let touch = e;
        if (e.touches) {
            touch = Array.from(e.touches).find(t => t.identifier === touchId);
            if (!touch) return;
        }

        let dx = touch.clientX - centerX;
        let dy = touch.clientY - centerY;
        const dist = Math.sqrt(dx*dx + dy*dy);
        const max = 40;

        if (dist > max) { dx *= max/dist; dy *= max/dist; }

        handle.style.transform = `translate(${dx}px, ${dy}px)`;

        // Throttling: Hanya kirim jika perubahan > 2% untuk menghemat bandwidth
        const valX = dx / max;
        const valY = -dy / max;
        
        if (Math.abs(valX - lastX) > 0.02 || Math.abs(valY - lastY) > 0.02) {
            sendAxis(axisX, valX);
            sendAxis(axisY, valY);
            lastX = valX;
            lastY = valY;
        }
    };

    const start = (e) => {
        if (e.cancelable) e.preventDefault();
        active = true;
        rect = joy.getBoundingClientRect();
        centerX = rect.left + rect.width/2;
        centerY = rect.top + rect.height/2;
        if (e.touches) touchId = e.changedTouches[0].identifier;
        joy.style.background = "rgba(255, 0, 51, 0.2)"; // ROG Red Feedback
    };

    const end = (e) => {
        if (e.touches && touchId !== null) {
            const stillTouching = Array.from(e.touches).some(t => t.identifier === touchId);
            if (stillTouching) return;
        }
        active = false;
        touchId = null;
        handle.style.transform = 'translate(0, 0)';
        joy.style.background = "rgba(255,255,255,0.05)";
        lastX = 0; lastY = 0;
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
