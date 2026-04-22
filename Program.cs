using Microsoft.AspNetCore.Builder;
using Microsoft.AspNetCore.Hosting;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;
using Microsoft.Extensions.Options;
using Microsoft.AspNetCore.Http;
using Nefarius.ViGEm.Client;
using Nefarius.ViGEm.Client.Targets;
using Nefarius.ViGEm.Client.Targets.Xbox360;
using System.Collections.Concurrent;
using System.Text.Json;
using System.IO;
using System.Net;
using System.Net.WebSockets;
using System.Runtime.InteropServices; // Tambahkan ini
using System.Net.Sockets;
using Nefarius.ViGEm.Client.Exceptions;

var builder = WebApplication.CreateBuilder(new WebApplicationOptions
{
    Args = args,
    // Memastikan ContentRoot selalu merujuk ke lokasi folder executable, 
    // sangat penting saat dijalankan dari Launcher/Shortcut.
    ContentRootPath = AppContext.BaseDirectory
});

// --- STATIC WEB HOSTING CONFIGURATION ---
string webRootPath = Path.Combine(builder.Environment.ContentRootPath, "wwwroot");

// Set WebRoot secara eksplisit
builder.WebHost.UseWebRoot(webRootPath);

if (!Directory.Exists(webRootPath)) Console.WriteLine($"[WARNING] wwwroot directory not found at: {webRootPath}");
Console.WriteLine($"[SYSTEM] Hosting web UI from: {webRootPath}");

builder.Services.ConfigureHttpJsonOptions(options => {
    options.SerializerOptions.PropertyNameCaseInsensitive = true;
    options.SerializerOptions.PropertyNamingPolicy = JsonNamingPolicy.CamelCase;
});

builder.WebHost.UseUrls("http://0.0.0.0:5000");

builder.Services.AddCors(options => {
    options.AddPolicy("AllowAll", b => b.AllowAnyOrigin().AllowAnyMethod().AllowAnyHeader());
});
builder.Services.AddSingleton<GamepadService>();
builder.Services.AddSingleton<MouseInputService>(); // Tambahkan MouseInputService
builder.Services.AddSingleton<KeyboardInputService>(); // Tambahkan KeyboardInputService
builder.Services.Configure<GamepadSettings>(builder.Configuration.GetSection("GamepadSettings"));

var app = builder.Build();

// Event listener untuk memantau perubahan konfigurasi (Hot-Reload)
app.Services.GetRequiredService<IOptionsMonitor<GamepadSettings>>().OnChange(newSettings =>
{
    Console.WriteLine($"[HOT-RELOAD] Security Token diperbarui menjadi: {newSettings.SecurityToken}");
});

app.UseDefaultFiles();
app.UseStaticFiles();
app.UseRouting();
app.UseCors("AllowAll");
app.UseWebSockets();

// --- HELPER: Token Validation Logic ---
bool IsTokenAuthorized(HttpContext context, string serverToken)
{
    // Cek token dari Query String ("tkn") atau Header ("X-Gamepad-Token")
    var requestToken = context.Request.Query["tkn"].ToString();
    if (string.IsNullOrEmpty(requestToken))
    {
        requestToken = context.Request.Headers["X-Gamepad-Token"].ToString();
    }

    if (string.IsNullOrEmpty(serverToken)) return false;
    // Menggunakan string.Equals untuk perbandingan yang konsisten
    return string.Equals(requestToken, serverToken, StringComparison.Ordinal);
}

// WebSocket Handler
app.Map("/ws", async (HttpContext context, GamepadService gamepadService, MouseInputService mouseService, KeyboardInputService kbService, IOptionsMonitor<GamepadSettings> settings) => {
    if (context.WebSockets.IsWebSocketRequest) {
        // Menggunakan settings.CurrentValue agar selalu mendapatkan token terbaru
        var requestToken = context.Request.Query["tkn"];
        var serverToken = settings.CurrentValue.SecurityToken;

        if (!IsTokenAuthorized(context, serverToken)) {
            context.Response.StatusCode = (int)HttpStatusCode.Forbidden;
            return;
        }

        using var webSocket = await context.WebSockets.AcceptWebSocketAsync();
        var buffer = new byte[1024 * 4];
        using var ms = new MemoryStream();
        
        try {
            while (webSocket.State == WebSocketState.Open) {
                ms.SetLength(0);
                WebSocketReceiveResult result;
                do {
                    result = await webSocket.ReceiveAsync(new ArraySegment<byte>(buffer), CancellationToken.None);
                    if (result.MessageType == WebSocketMessageType.Close) break;
                    ms.Write(buffer, 0, result.Count);
                } while (!result.EndOfMessage);

                if (result.MessageType == WebSocketMessageType.Close) break;
                if (ms.Length == 0) continue;

                try {
                    using var doc = JsonDocument.Parse(ms.ToArray());
                    var data = doc.RootElement;
                    if (!data.TryGetProperty("t", out var typeProp)) continue;
                    string type = typeProp.GetString() ?? "";

                    if (type == "i") gamepadService.SetButton(data.GetProperty("id").GetString() ?? "", data.GetProperty("a").GetString() ?? "");
                    else if (type == "a") gamepadService.SetAxis(data.GetProperty("ax").GetString() ?? "", (float)data.GetProperty("v").GetDouble());
                    else if (type == "m") mouseService.MoveMouse(data.GetProperty("x").GetInt32(), data.GetProperty("y").GetInt32());
                    else if (type == "mc") {
                        string btn = data.GetProperty("b").GetString() ?? "left";
                        string act = data.GetProperty("a").GetString() ?? "click";
                        if (btn == "left") {
                            if (act == "down") mouseService.SetLeftButton(true);
                            else if (act == "up") mouseService.SetLeftButton(false);
                            else mouseService.LeftClick();
                        } else if (btn == "right") mouseService.RightClick();
                    }
                    else if (type == "ms") mouseService.ScrollMouse(data.GetProperty("d").GetInt32());
                    else if (type == "k") kbService.SendText(data.GetProperty("txt").GetString() ?? "");
                } catch { /* Ignored for performance */ }
            }
        } catch (Exception ex) {
            Console.WriteLine($"[WS DISCONNECT] {ex.Message}");
        } finally {
            if (webSocket.State == WebSocketState.Open)
                await webSocket.CloseAsync(WebSocketCloseStatus.NormalClosure, "Closing", CancellationToken.None);
        }
    } else {
        context.Response.StatusCode = (int)HttpStatusCode.BadRequest;
    }
});

// --- API SECURITY FILTER ---
var protectedApi = app.MapGroup("/api").AddEndpointFilter(async (context, next) => {
    var settings = context.HttpContext.RequestServices.GetRequiredService<IOptionsMonitor<GamepadSettings>>();
    if (!IsTokenAuthorized(context.HttpContext, settings.CurrentValue.SecurityToken))
    {
        return Results.Json(new { error = "Unauthorized: Invalid or missing security token" }, statusCode: 403);
    }
    return await next(context);
});

// Paksa inisialisasi GamepadService agar controller langsung "tercolok" saat server start
var gamepad = app.Services.GetRequiredService<GamepadService>();

// --- UDP DISCOVERY SERVICE (Auto-Discovery for Mobile Clients) ---
_ = Task.Run(async () => {
    try {
        using var udpClient = new UdpClient();
        udpClient.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
        udpClient.Client.Bind(new IPEndPoint(IPAddress.Any, 5001));
        Console.WriteLine("[SYSTEM] UDP Discovery listener active on port 5001");

        while (true) {
            try {
                // Gunakan ReceiveAsync tanpa timeout agar thread tidak sibuk melempar exception
                var result = await udpClient.ReceiveAsync();
                string message = System.Text.Encoding.UTF8.GetString(result.Buffer).Trim();
                
                if (message == "GAMEPAD_QUERY") {
                    // Balas dengan informasi Nama PC dan Port agar client Android bisa menampilkan daftar server
                    string responseData = $"GAMEPAD_RESPONSE|{Environment.MachineName}|5000";
                    byte[] response = System.Text.Encoding.UTF8.GetBytes(responseData);
                    await udpClient.SendAsync(response, response.Length, result.RemoteEndPoint);
                    Console.WriteLine($"[DISCOVERY] Responded to {result.RemoteEndPoint.Address} (PC: {Environment.MachineName})");
                }
            } catch (Exception) {
                await Task.Delay(2000);
            }
        }
    } catch (Exception ex) {
        Console.WriteLine($"[CRITICAL] UDP Service failed to start: {ex.Message}");
    }
});

app.MapGet("/api/health", () => Results.Ok(new { status = "ok" }));

app.MapGet("/api/config", () => {
    Console.WriteLine("API: Request Config dari HP");
    return Results.Json(new ConfigResponse {
        Buttons = new List<GamepadButton> {
            new() { Id = "B0", Label = "A", Action = "A" },
            new() { Id = "B1", Label = "B", Action = "B" },
            new() { Id = "B2", Label = "X", Action = "X" },
            new() { Id = "B3", Label = "Y", Action = "Y" },
            new() { Id = "B4", Label = "LB", Action = "LB" },
            new() { Id = "B5", Label = "RB", Action = "RB" },
            new() { Id = "B6", Label = "LT", Action = "LT" },
            new() { Id = "B7", Label = "RT", Action = "RT" },
            new() { Id = "B8", Label = "SELECT", Action = "BACK" },
            new() { Id = "B9", Label = "START", Action = "START" },
            new() { Id = "B10", Label = "L3", Action = "L3" },
            new() { Id = "B11", Label = "R3", Action = "R3" },
            new() { Id = "B12", Label = "UP", Action = "UP" },
            new() { Id = "B13", Label = "DOWN", Action = "DOWN" },
            new() { Id = "B14", Label = "LEFT", Action = "LEFT" },
            new() { Id = "B15", Label = "RIGHT", Action = "RIGHT" },
            new() { Id = "B16", Label = "HOME", Action = "GUIDE" }
        }
    });
});

protectedApi.MapPost("/input", (GamepadService service, InputRequest input) => {
    service.SetButton(input.ButtonId ?? "", input.Action ?? "");
    return Results.Ok(new { status = "success" });
});

protectedApi.MapPost("/axis", (GamepadService service, AxisRequest request) => {
    service.SetAxis(request.Axis ?? "", request.Value ?? 0);
    return Results.Ok(new { status = "success" });
});

protectedApi.MapPost("/disconnect", (GamepadService service) => {
    service.DisconnectGamepad();
    return Results.Ok(new { message = "Virtual controller disconnected" });
});

protectedApi.MapPost("/connect", (GamepadService service) => {
    service.ConnectGamepad();
    return Results.Ok(new { message = "Virtual controller connected" });
});

// --- API untuk Mouse ---
protectedApi.MapPost("/mouse/move", (MouseInputService service, MouseMoveRequest request) => {
    service.MoveMouse(request.DeltaX, request.DeltaY);
    return Results.Ok(new { status = "success" });
});

protectedApi.MapPost("/mouse/click", (MouseInputService service, MouseClickRequest request) => {
    string btn = request.Button.ToLower();
    string act = request.Action.ToLower();

    if (btn == "left") {
        if (act == "down") service.SetLeftButton(true);
        else if (act == "up") service.SetLeftButton(false);
        else service.LeftClick();
    } else if (btn == "right") service.RightClick();
    
    return Results.Ok(new { status = "success" });
});

protectedApi.MapPost("/mouse/scroll", (MouseInputService service, MouseScrollRequest request) => {
    service.ScrollMouse(request.Delta);
    return Results.Ok(new { status = "success" });
});

protectedApi.MapPost("/keyboard/text", (KeyboardInputService service, KeyboardTextRequest request) => {
    service.SendText(request.Text ?? "");
    return Results.Ok(new { status = "success" });
});

// --- END API untuk Mouse ---
app.Run();

// --- DEFINISI CLASS ---
public class GamepadService : IDisposable {
    private readonly ViGEmClient? _client;
    private readonly IXbox360Controller? _gamepad;
    private readonly ConcurrentDictionary<Xbox360Button, bool> _buttons = new();
    private readonly ConcurrentDictionary<string, short> _axes = new();
    private readonly ConcurrentDictionary<string, byte> _triggers = new();
    private bool _isConnected = false;
    private bool _driverInstalled = false;

    // Map ID dari Client (B0, B1, dsb) ke Xbox360Button
    private static readonly Dictionary<string, Xbox360Button> ButtonMap = new() {
        { "0", Xbox360Button.A }, { "1", Xbox360Button.B }, { "2", Xbox360Button.X }, { "3", Xbox360Button.Y },
        { "4", Xbox360Button.LeftShoulder }, { "5", Xbox360Button.RightShoulder },
        { "8", Xbox360Button.Back }, { "9", Xbox360Button.Start },
        { "10", Xbox360Button.LeftThumb }, { "11", Xbox360Button.RightThumb },
        { "12", Xbox360Button.Up }, { "13", Xbox360Button.Down }, { "14", Xbox360Button.Left }, { "15", Xbox360Button.Right },
        { "16", Xbox360Button.Guide }
    };

    public GamepadService() {
        try {
            _client = new ViGEmClient();
            _gamepad = _client.CreateXbox360Controller();
            _driverInstalled = true;
            
            // Inisialisasi default state
            _axes["LX"] = 0; _axes["LY"] = 0; _axes["RX"] = 0; _axes["RY"] = 0;
            _triggers["LT"] = 0; _triggers["RT"] = 0;

            ConnectGamepad();
        } catch (VigemBusNotFoundException) {
            Console.WriteLine("❌ CRITICAL: ViGEmBus Driver NOT FOUND! Virtual Controller emulation disabled.");
            Console.WriteLine("👉 Please install the driver using the Launcher or download from ViGEm website.");
            _driverInstalled = false;
        } catch (Exception ex) {
            Console.WriteLine($"❌ ERROR: Failed to initialize ViGEm: {ex.Message}");
            _driverInstalled = false;
        }
    }

    public void ConnectGamepad() {
        if (!_driverInstalled || _isConnected || _gamepad == null) {
            if (!_driverInstalled) Console.WriteLine("⚠️ WARNING: Gamepad initialization skipped (Driver missing).");
            return;
        }
        try {
            _gamepad.Connect();
            _isConnected = true;
            Console.WriteLine("🎮 SUCCESS: Virtual Xbox 360 Controller connected.");
            // Kirim report awal agar terdeteksi oleh Windows & Gamepad Testers
            _gamepad.SubmitReport();
        } catch (Exception ex) {
            Console.WriteLine($"❌ ERROR: Connection failed: {ex.Message}");
        }
    }

    public void DisconnectGamepad() {
        if (!_driverInstalled || !_isConnected || _gamepad == null) return;
        try {
            _gamepad.Disconnect();
            _isConnected = false;
            Console.WriteLine("🔌 INFO: Virtual Controller disconnected.");
        } catch (Exception ex) {
            Console.WriteLine($"❌ ERROR: Disconnect failed: {ex.Message}");
        }
    }

    public void SetButton(string id, string action) {
        if (!_driverInstalled || _gamepad == null || !_isConnected) return;
        bool pressed = action.ToLower() == "down";
        if (string.IsNullOrEmpty(id)) return;
        string name = id.ToUpper().Replace("B", "").Trim();

        lock (_gamepad) {
            if (name == "6") _gamepad.SetSliderValue(Xbox360Slider.LeftTrigger, (byte)(pressed ? 255 : 0));
            else if (name == "7") _gamepad.SetSliderValue(Xbox360Slider.RightTrigger, (byte)(pressed ? 255 : 0));
            else if (ButtonMap.TryGetValue(name, out var btn)) _gamepad.SetButtonState(btn, pressed);
            _gamepad.SubmitReport();
        }
    }

    public void SetAxis(string axis, float value) {
        if (!_driverInstalled || _gamepad == null || !_isConnected) return;

        string key = axis.ToUpper();
        // Invert Y-axis logic: mobile client sends -1 for Up, Windows expects 1 (32767) for Up.
        float adjustedValue = (key == "LY" || key == "RY") ? -value : value;
        short shortValue = (short)Math.Clamp(adjustedValue * 32767, -32768, 32767);
        
        if (_axes.TryGetValue(key, out short current) && current == shortValue) return;
        _axes[key] = shortValue;

        lock (_gamepad) {
            if (key == "LT") _gamepad.SetSliderValue(Xbox360Slider.LeftTrigger, (byte)Math.Clamp(value * 255, 0, 255));
            else if (key == "RT") _gamepad.SetSliderValue(Xbox360Slider.RightTrigger, (byte)Math.Clamp(value * 255, 0, 255));
            else if (key == "LX") _gamepad.SetAxisValue(Xbox360Axis.LeftThumbX, shortValue);
            else if (key == "LY") _gamepad.SetAxisValue(Xbox360Axis.LeftThumbY, shortValue);
            else if (key == "RX") _gamepad.SetAxisValue(Xbox360Axis.RightThumbX, shortValue);
            else if (key == "RY") _gamepad.SetAxisValue(Xbox360Axis.RightThumbY, shortValue);
            _gamepad.SubmitReport();
        }
    }

    public void Dispose() { _gamepad?.Disconnect(); _client?.Dispose(); }
}

public class GamepadSettings { public string SecurityToken { get; set; } = "DefaultSecretToken"; }

public class ConfigResponse { public List<GamepadButton> Buttons { get; set; } = new(); }
public class GamepadButton { public string Id { get; set; } = ""; public string Label { get; set; } = ""; public string Action { get; set; } = ""; }
public class InputRequest { public string? ButtonId { get; set; } public string? Action { get; set; } }
public class AxisRequest { public string? Axis { get; set; } public float? Value { get; set; } }

// --- P/Invoke untuk Mouse Input ---
internal static class NativeMethods
{
    [DllImport("user32.dll", SetLastError = true)]
    public static extern uint SendInput(uint nInputs, [MarshalAs(UnmanagedType.LPArray, SizeParamIndex = 0)] INPUT[] pInputs, int cbSize);

    [StructLayout(LayoutKind.Sequential)]
    public struct INPUT
    {
        public uint type;
        public InputUnion u;
    }

    [StructLayout(LayoutKind.Explicit)]
    public struct InputUnion
    {
        [FieldOffset(0)] public MOUSEINPUT mi;
        [FieldOffset(0)] public KEYBDINPUT ki;
        [FieldOffset(0)] public HARDWAREINPUT hi;
    }

    [StructLayout(LayoutKind.Sequential)]
    public struct MOUSEINPUT
    {
        public int dx;
        public int dy;
        public int mouseData;
        public uint dwFlags;
        public uint time;
        public IntPtr dwExtraInfo;
    }

    [StructLayout(LayoutKind.Sequential)]
    public struct KEYBDINPUT
    {
        public ushort wVk;
        public ushort wScan;
        public uint dwFlags;
        public uint time;
        public IntPtr dwExtraInfo;
    }

    [StructLayout(LayoutKind.Sequential)]
    public struct HARDWAREINPUT
    {
        public uint uMsg;
        public ushort wParamL;
        public ushort wParamH;
    }

    public const uint INPUT_MOUSE = 0;
    public const uint INPUT_KEYBOARD = 1;

    public const uint MOUSEEVENTF_MOVE = 0x0001;
    public const uint MOUSEEVENTF_LEFTDOWN = 0x0002;
    public const uint MOUSEEVENTF_LEFTUP = 0x0004;
    public const uint MOUSEEVENTF_RIGHTDOWN = 0x0008;
    public const uint MOUSEEVENTF_RIGHTUP = 0x0010;
    public const uint MOUSEEVENTF_WHEEL = 0x0800;

    public const uint KEYEVENTF_KEYUP = 0x0002;
    public const uint KEYEVENTF_UNICODE = 0x0004;
}

public class MouseInputService
{
    private void SendMouseInput(NativeMethods.MOUSEINPUT mi)
    {
        var inputs = new NativeMethods.INPUT[]
        {
            new() {
                type = NativeMethods.INPUT_MOUSE,
                u = new NativeMethods.InputUnion { mi = mi }
            }
        };

        if (NativeMethods.SendInput(1, inputs, Marshal.SizeOf<NativeMethods.INPUT>()) == 0)
        {
            Console.WriteLine($"[ERROR] SendInput Mouse failed with error code: {Marshal.GetLastWin32Error()}");
        }
    }

    public void MoveMouse(int deltaX, int deltaY) => 
        SendMouseInput(new NativeMethods.MOUSEINPUT { dx = deltaX, dy = deltaY, dwFlags = NativeMethods.MOUSEEVENTF_MOVE });

    public void SetLeftButton(bool down) => 
        SendMouseInput(new NativeMethods.MOUSEINPUT { dwFlags = down ? NativeMethods.MOUSEEVENTF_LEFTDOWN : NativeMethods.MOUSEEVENTF_LEFTUP });

    public void LeftClick()
    {
        SetLeftButton(true);
        SetLeftButton(false);
    }

    public void RightClick()
    {
        SendMouseInput(new NativeMethods.MOUSEINPUT { dwFlags = NativeMethods.MOUSEEVENTF_RIGHTDOWN });
        SendMouseInput(new NativeMethods.MOUSEINPUT { dwFlags = NativeMethods.MOUSEEVENTF_RIGHTUP });
    }

    public void ScrollMouse(int delta) => 
        SendMouseInput(new NativeMethods.MOUSEINPUT { mouseData = delta, dwFlags = NativeMethods.MOUSEEVENTF_WHEEL });
}

public class KeyboardInputService
{
    public void SendText(string text)
    {
        if (string.IsNullOrEmpty(text)) return;

        foreach (char c in text)
        {
            var inputs = new NativeMethods.INPUT[]
            {
                new() {
                    type = NativeMethods.INPUT_KEYBOARD,
                    u = new NativeMethods.InputUnion {
                        ki = new NativeMethods.KEYBDINPUT { wScan = c, dwFlags = NativeMethods.KEYEVENTF_UNICODE }
                    }
                },
                new() {
                    type = NativeMethods.INPUT_KEYBOARD,
                    u = new NativeMethods.InputUnion {
                        ki = new NativeMethods.KEYBDINPUT { wScan = c, dwFlags = NativeMethods.KEYEVENTF_UNICODE | NativeMethods.KEYEVENTF_KEYUP }
                    }
                }
            };

            NativeMethods.SendInput(2, inputs, Marshal.SizeOf<NativeMethods.INPUT>());
        }
    }
}

public class MouseMoveRequest { public int DeltaX { get; set; } public int DeltaY { get; set; } }
public class MouseClickRequest { public string Button { get; set; } = ""; public string Action { get; set; } = "click"; } 
public class MouseScrollRequest { public int Delta { get; set; } }
public class KeyboardTextRequest { public string? Text { get; set; } }
