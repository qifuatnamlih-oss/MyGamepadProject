﻿﻿﻿﻿﻿﻿﻿
using Microsoft.AspNetCore.Builder;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.StaticFiles;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;
using Microsoft.Extensions.Hosting;
using Microsoft.AspNetCore.Http;
using Nefarius.ViGEm.Client;
using Nefarius.ViGEm.Client.Targets;
using Nefarius.ViGEm.Client.Targets.Xbox360;

var appPath = Path.GetDirectoryName(Environment.ProcessPath) ?? AppContext.BaseDirectory;
var wwwrootPath = Path.Combine(appPath, "wwwroot");

var builder = WebApplication.CreateBuilder(new WebApplicationOptions
{
    ContentRootPath = appPath,
    WebRootPath = appPath,  // Set to app path to avoid warning
    Args = args
});

var serverIp = builder.Configuration["ServerSettings:IP"] ?? "0.0.0.0";
var serverPort = builder.Configuration["ServerSettings:Port"] ?? "5000";
builder.WebHost.UseUrls($"http://{serverIp}:{serverPort}");

// Suppress static files warning if wwwroot doesn't exist at expected path
builder.Logging.AddFilter("Microsoft.AspNetCore.StaticFiles.StaticFileMiddleware", LogLevel.Error);

builder.Services.AddSingleton<GamepadService>();

var app = builder.Build();

// Use explicit physical directory for wwwroot
if (Directory.Exists(wwwrootPath))
{
    var staticFileOptions = new StaticFileOptions
    {
        FileProvider = new Microsoft.Extensions.FileProviders.PhysicalFileProvider(wwwrootPath),
        RequestPath = ""
    };
    app.UseDefaultFiles(new DefaultFilesOptions
    {
        FileProvider = new Microsoft.Extensions.FileProviders.PhysicalFileProvider(wwwrootPath),
        RequestPath = ""
    });
    app.UseStaticFiles(staticFileOptions);
}
else
{
    app.UseDefaultFiles();
    app.UseStaticFiles();
}

app.MapGet("/api/config", (GamepadService service) => Results.Ok(service.GetConfig()));

app.MapPost("/api/config", (GamepadService service, ConfigRequest request) => {
    service.UpdateConfig(request.Buttons);
    return Results.Ok(service.GetConfig());
});

app.MapPost("/api/input", (GamepadService service, InputRequest input) => {
    if (!service.ProcessInput(input))
        return Results.BadRequest(new { error = "Button atau action tidak valid" });

    return Results.Ok();
});

app.MapPost("/api/axis", (GamepadService service, AxisRequest request) => {
    if (request == null || !service.ProcessAxis(request))
        return Results.BadRequest(new { error = "Axis atau value tidak valid" });
    return Results.Ok();
});

app.MapGet("/api/health", () => Results.Ok(new { status = "ok" }));

app.Lifetime.ApplicationStarted.Register(() => Console.WriteLine("🎮 Server gamepad siap di http://0.0.0.0:5000"));
app.Lifetime.ApplicationStarted.Register(() => Console.WriteLine("💡 Akses dari HP di jaringan yang sama menggunakan alamat IP PC Anda"));

app.Run();

public class GamepadService : IDisposable
{
    private readonly ViGEmClient _client;
    private readonly IXbox360Controller _gamepad;
    private readonly object _sync = new();
    private List<ButtonBinding> _bindings = DefaultBindings();

    public GamepadService()
    {
        _client = new ViGEmClient();
        _gamepad = _client.CreateXbox360Controller();
        _gamepad.Connect();
        Console.WriteLine("🎮 Gamepad Virtual Xbox 360 Berhasil Aktif!");
    }

    public ConfigResponse GetConfig()
    {
        lock (_sync)
        {
            return new ConfigResponse(
                Buttons: _bindings.ToList(), // Kembalikan salinan untuk thread-safety
                AvailableActions: new[] { "A", "B", "X", "Y", "LB", "RB", "UP", "DOWN", "LEFT", "RIGHT", "START", "BACK" }
            );
        }
    }

    public void UpdateConfig(IEnumerable<ButtonBindingRequest>? buttons)
    {
        if (buttons is null)
            return;

        var updated = buttons
            .Where(b => !string.IsNullOrWhiteSpace(b.Id))
            .Select(b => new ButtonBinding(
                Id: b.Id,
                Label: string.IsNullOrWhiteSpace(b.Label) ? b.Id : b.Label,
                Action: string.IsNullOrWhiteSpace(b.Action) ? "A" : b.Action.ToUpperInvariant()
            ))
            .ToList();

        if (updated.Count > 0)
        {
            lock (_sync)
            {
                _bindings = updated;
            }
        }
    }

    public bool ProcessInput(InputRequest input)
    {
        if (input is null || string.IsNullOrWhiteSpace(input.ButtonId) || string.IsNullOrWhiteSpace(input.Action))
            return false;

        var action = input.Action.Trim().ToLowerInvariant();
        var pressed = action == "down";
        if (!pressed && action != "up")
            return false;

        ButtonBinding? binding;
        lock (_sync)
        {
            binding = _bindings.FirstOrDefault(b => string.Equals(b.Id, input.ButtonId, StringComparison.OrdinalIgnoreCase));
            if (binding is null)
            {
                binding = _bindings.FirstOrDefault(b => string.Equals(b.Action, input.ButtonId, StringComparison.OrdinalIgnoreCase));
            }
        }

        if (binding is null)
            return false;

        bool success = ApplyButton(binding.Action, pressed);
        if (success) _gamepad.SubmitReport();
        return success;
    }

    public bool ProcessAxis(AxisRequest request)
    {
        if (request is null || string.IsNullOrWhiteSpace(request.Stick))
            return false;

        // Konversi float (-1.0 ke 1.0) menjadi short (-32768 ke 32767) untuk ViGEm
        short valX = (short)Math.Clamp(request.X * 32767, -32768, 32767);
        short valY = (short)Math.Clamp(request.Y * 32767, -32768, 32767);

        if (request.Stick.Equals("Left", StringComparison.OrdinalIgnoreCase))
        {
            _gamepad.SetAxisValue(Xbox360Axis.LeftThumbX, valX);
            _gamepad.SetAxisValue(Xbox360Axis.LeftThumbY, (short)-valY); // Inversi Y
            _gamepad.SubmitReport();
            return true;
        }
        else if (request.Stick.Equals("Right", StringComparison.OrdinalIgnoreCase))
        {
            _gamepad.SetAxisValue(Xbox360Axis.RightThumbX, valX);
            _gamepad.SetAxisValue(Xbox360Axis.RightThumbY, (short)-valY); // Inversi Y
            _gamepad.SubmitReport();
            return true;
        }
        return false;
    }

    private bool ApplyButton(string action, bool pressed)
    {
        switch (action.ToUpperInvariant())
        {
            case "A": _gamepad.SetButtonState(Xbox360Button.A, pressed); return true;
            case "B": _gamepad.SetButtonState(Xbox360Button.B, pressed); return true;
            case "X": _gamepad.SetButtonState(Xbox360Button.X, pressed); return true;
            case "Y": _gamepad.SetButtonState(Xbox360Button.Y, pressed); return true;
            case "LB": _gamepad.SetButtonState(Xbox360Button.LeftShoulder, pressed); return true;
            case "RB": _gamepad.SetButtonState(Xbox360Button.RightShoulder, pressed); return true;
            case "UP": _gamepad.SetButtonState(Xbox360Button.Up, pressed); return true;
            case "DOWN": _gamepad.SetButtonState(Xbox360Button.Down, pressed); return true;
            case "LEFT": _gamepad.SetButtonState(Xbox360Button.Left, pressed); return true;
            case "RIGHT": _gamepad.SetButtonState(Xbox360Button.Right, pressed); return true;
            case "START": _gamepad.SetButtonState(Xbox360Button.Start, pressed); return true;
            case "BACK": _gamepad.SetButtonState(Xbox360Button.Back, pressed); return true;
            default: return false;
        }
    }

    private static List<ButtonBinding> DefaultBindings() => new()
    {
        new ButtonBinding("btn1", "Button A", "A"),
        new ButtonBinding("btn2", "Button B", "B"),
        new ButtonBinding("btn3", "Button X", "X"),
        new ButtonBinding("btn4", "Button Y", "Y"),
        new ButtonBinding("btn5", "Button LB", "LB"),
        new ButtonBinding("btn6", "Button RB", "RB"),
        new ButtonBinding("btn7", "DPad UP", "UP"),
        new ButtonBinding("btn8", "DPad DOWN", "DOWN"),
        new ButtonBinding("btn9", "DPad LEFT", "LEFT"),
        new ButtonBinding("btn10", "DPad RIGHT", "RIGHT"),
        new ButtonBinding("btn11", "Button START", "START"),
        new ButtonBinding("btn12", "Button BACK", "BACK")
    };

    public void Dispose()
    {
        _gamepad?.Disconnect();
        _client?.Dispose();
        GC.SuppressFinalize(this);
    }
}

public record ConfigRequest(IEnumerable<ButtonBindingRequest>? Buttons);
public record ButtonBindingRequest(string Id, string Label, string Action);
public record ConfigResponse(IEnumerable<ButtonBinding> Buttons, IEnumerable<string> AvailableActions);
public record ButtonBinding(string Id, string Label, string Action);
public record InputRequest(string ButtonId, string Action);
public record AxisRequest(string Stick, float X, float Y);
