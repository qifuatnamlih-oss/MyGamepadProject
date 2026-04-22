using System;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Windows.Forms;
using System.Runtime.Versioning;
using System.Text.Json;

namespace MyGamepadLauncher;

[SupportedOSPlatform("windows")]
public partial class Form1 : Form
{
    private Button btnEditToken = null!;
    private Button btnSetupAdb = null!;
    private Button btnStartServer = null!;
    private Button btnCopyLog = null!;
    private Button btnOpenWeb = null!;
    private Button btnResetGamepad = null!;
    private Button btnRefreshDriver = null!;
    private Button btnClearLog = null!;
    private NotifyIcon trayIcon = null!;
    private ContextMenuStrip trayMenu = null!;
    private Label lblIpAddress = null!;
    
    // Gaming Theme Colors
    private readonly Color ColorBackground = Color.FromArgb(15, 15, 15);
    private readonly Color ColorAccent = Color.FromArgb(255, 0, 51); // ROG Red
    private readonly Color ColorText = Color.FromArgb(240, 240, 240);
    private readonly Color ColorSuccess = Color.FromArgb(0, 255, 153);
    private readonly Color ColorDanger = Color.FromArgb(255, 46, 46);
    private Label lblViGEmStatus = null!;
    private LinkLabel lnkViGEmDownload = null!;
    private RichTextBox txtLog = null!;
    private ToolStripMenuItem trayStartStopItem = null!;
    private ToolStripMenuItem trayAdbItem = null!;
    private bool _isExiting = false;
    private Process? adbProcess;
    private string securityToken = "DefaultSecretToken";
    private Process? serverProcess;
    private System.Windows.Forms.Timer adbDiscoveryTimer = null!;
    private bool isDeviceConnectedViaAdb = false;
    private string? _cachedAdbPath;

    public Form1()
    {
        InitializeComponent();
        InitializeCustomComponents();
        LoadSecurityToken();
        bool isDriverReady = CheckViGEmStatus();
        this.FormClosing += Form1_FormClosing; // Tambahkan event closing
        this.Resize += Form1_Resize; // Deteksi saat jendela di-minimize

        // Otomatis jalankan server jika driver tersedia
        if (isDriverReady)
        {
            Log("[AUTO] Driver detected, starting server automatically...");
            BtnStartServer_Click(this, EventArgs.Empty);
        }
    }

    private void Form1_Resize(object? sender, EventArgs e)
    {
        if (this.WindowState == FormWindowState.Minimized)
        {
            HideToTray();
        }
    }

    private void HideToTray()
    {
        this.Hide();
        this.ShowInTaskbar = false;
        trayIcon.Visible = true;
        trayIcon.ShowBalloonTip(2000, "MyGamepad Launcher", "Server is still running in the background.", ToolTipIcon.Info);
    }

    private void ShowForm()
    {
        this.Show();
        this.WindowState = FormWindowState.Normal;
        this.ShowInTaskbar = true;
        trayIcon.Visible = false;
        this.Activate();
    }

    private void Form1_FormClosing(object? sender, FormClosingEventArgs e)
    {
        // Minimize ke tray alih-alih menutup aplikasi saat tombol 'X' diklik,
        // kecuali jika user memilih 'Exit' dari menu Tray.
        if (!_isExiting && e.CloseReason == CloseReason.UserClosing)
        {
            e.Cancel = true;
            HideToTray();
            return;
        }

        try {
            if (trayIcon != null) {
                trayIcon.Visible = false;
                trayIcon.Dispose();
            }
            if (serverProcess != null && !serverProcess.HasExited) serverProcess.Kill(true);
            if (adbProcess != null && !adbProcess.HasExited) adbProcess.Kill(true);

            // Bersihkan port forwarding sebelum keluar
            Log("[CLEANUP] Removing ADB reverse rules...");
            string? adbPath = GetAdbPath();
            if (adbPath != null) 
            {
                Process.Start(new ProcessStartInfo(adbPath, "reverse --remove-all") { CreateNoWindow = true, UseShellExecute = false });
                Process.Start(new ProcessStartInfo(adbPath, "kill-server") { CreateNoWindow = true, UseShellExecute = false });
            }
            
            Process.Start(new ProcessStartInfo("taskkill", "/F /IM adb.exe /T") { CreateNoWindow = true, UseShellExecute = false });
        } catch { }
    }

    private bool CheckViGEmStatus(bool triggerAutoStart = false)
    {
        bool isInstalled = false;
        try
        {
            // Gunakan RegistryView.Registry64 untuk memastikan deteksi akurat di sistem x64
            using (var baseKey = Microsoft.Win32.RegistryKey.OpenBaseKey(Microsoft.Win32.RegistryHive.LocalMachine, Microsoft.Win32.RegistryView.Registry64))
            using (var key = baseKey.OpenSubKey(@"SYSTEM\CurrentControlSet\Services\ViGEmBus"))
            {
                isInstalled = (key != null);
            }

            if (isInstalled)
            {
                lblViGEmStatus.Text = "ViGEmBus Driver: Installed & Ready";
                lblViGEmStatus.ForeColor = ColorSuccess;
                lnkViGEmDownload.Visible = false;
                btnStartServer.Enabled = true;

                // Otomatisasi: Jalankan server jika terdeteksi dan server belum berjalan
                if (triggerAutoStart && (serverProcess == null || serverProcess.HasExited))
                {
                    BtnStartServer_Click(btnStartServer, EventArgs.Empty);
                }
            }
            else
            {
                lblViGEmStatus.Text = "ViGEmBus Driver: NOT FOUND";
                lblViGEmStatus.ForeColor = ColorDanger;
                lnkViGEmDownload.Visible = true;
                btnStartServer.Enabled = false;
                Log("[CRITICAL] ViGEmBus driver not detected. Virtual gamepad disabled.");
            }
            UpdateTrayMenuState();
        }
        catch (Exception ex)
        {
            lblViGEmStatus.Text = "ViGEmBus Check Failed";
            Log("[CRITICAL] Error checking ViGEmBus: " + ex.Message);
            return false;
        }
        return isInstalled;
    }

    private void InitializeCustomComponents()
    {
        this.Text = "ROG | COMMAND CENTER";
        this.Size = new Size(600, 400);
        this.BackColor = ColorBackground;
        this.ForeColor = ColorText;
        this.Font = new Font("Segoe UI", 9, FontStyle.Regular);
        this.FormBorderStyle = FormBorderStyle.FixedSingle;

        // Decorative Top Neon Bar
        Panel pnlNeon = new Panel();
        pnlNeon.Dock = DockStyle.Top;
        pnlNeon.Height = 2;
        pnlNeon.BackColor = ColorAccent;
        this.Controls.Add(pnlNeon);

        this.MaximizeBox = false;

        btnSetupAdb = new Button();
        btnSetupAdb.Text = "INITIALIZE ADB";
        btnSetupAdb.Location = new Point(20, 20);
        btnSetupAdb.Size = new Size(120, 40);
        btnSetupAdb.FlatStyle = FlatStyle.Flat;
        btnSetupAdb.FlatAppearance.BorderSize = 1;
        btnSetupAdb.FlatAppearance.BorderColor = ColorAccent;
        btnSetupAdb.BackColor = Color.FromArgb(30, 30, 30);
        btnSetupAdb.FlatAppearance.MouseOverBackColor = Color.FromArgb(45, 10, 15);
        btnSetupAdb.FlatAppearance.MouseDownBackColor = Color.FromArgb(80, 20, 25);
        btnSetupAdb.Cursor = Cursors.Hand;
        btnSetupAdb.Click += BtnSetupAdb_Click;

        this.Controls.Add(btnSetupAdb);

        btnStartServer = new Button();
        btnStartServer.Text = "START ENGINE";
        btnStartServer.Location = new Point(150, 20);
        btnStartServer.Size = new Size(120, 40);
        btnStartServer.FlatStyle = FlatStyle.Flat;
        btnStartServer.FlatAppearance.BorderSize = 0;
        btnStartServer.BackColor = ColorAccent;
        btnStartServer.FlatAppearance.MouseOverBackColor = Color.FromArgb(255, 50, 80);
        btnStartServer.FlatAppearance.MouseDownBackColor = Color.FromArgb(200, 0, 30);
        btnStartServer.ForeColor = Color.Black;
        btnStartServer.Font = new Font("Segoe UI", 9, FontStyle.Bold);
        btnStartServer.Cursor = Cursors.Hand;
        btnStartServer.Click += BtnStartServer_Click;
        this.Controls.Add(btnStartServer);

        btnCopyLog = new Button();
        btnCopyLog.Text = "EXPORT LOGS";
        btnCopyLog.Location = new Point(20, 342);
        btnCopyLog.Size = new Size(110, 28);
        btnCopyLog.FlatStyle = FlatStyle.Flat;
        btnCopyLog.FlatAppearance.BorderSize = 1;
        btnCopyLog.FlatAppearance.BorderColor = Color.FromArgb(60, 60, 60);
        btnCopyLog.BackColor = Color.FromArgb(45, 45, 45);
        btnCopyLog.ForeColor = Color.FromArgb(200, 200, 200);
        btnCopyLog.Font = new Font("Segoe UI", 7, FontStyle.Bold);
        btnCopyLog.Click += (s, e) => {
            if (!string.IsNullOrEmpty(txtLog.Text)) {
                Clipboard.SetText(txtLog.Text);
                MessageBox.Show("Logs copied to clipboard!", "MyGamepad", MessageBoxButtons.OK, MessageBoxIcon.Information);
            }
        };
        this.Controls.Add(btnCopyLog);

        btnResetGamepad = new Button();
        btnResetGamepad.Text = "RESET GAMEPAD";
        btnResetGamepad.Location = new Point(230, 342);
        btnResetGamepad.Size = new Size(115, 28);
        btnResetGamepad.FlatStyle = FlatStyle.Flat;
        btnResetGamepad.FlatAppearance.BorderSize = 1;
        btnResetGamepad.FlatAppearance.BorderColor = Color.FromArgb(60, 60, 60);
        btnResetGamepad.BackColor = Color.FromArgb(45, 45, 45);
        btnResetGamepad.ForeColor = Color.FromArgb(200, 200, 200);
        btnResetGamepad.Font = new Font("Segoe UI", 7, FontStyle.Bold);
        btnResetGamepad.Click += async (sender, e) => {
            btnResetGamepad.Enabled = false;
            btnResetGamepad.Text = "RESETTING...";
            try {
                using var client = new System.Net.Http.HttpClient();
                // Gunakan token keamanan yang dikonfigurasi
                client.DefaultRequestHeaders.Add("X-Gamepad-Token", securityToken);
                
                var dsc = await client.PostAsync("http://localhost:5000/api/disconnect", null);
                await Task.Delay(500);
                var con = await client.PostAsync("http://localhost:5000/api/connect", null);

                if (dsc.IsSuccessStatusCode && con.IsSuccessStatusCode)
                    Log("[SYSTEM] Virtual controller reset successfully.");
                else
                    Log($"[ERROR] Reset failed (Status: {dsc.StatusCode}/{con.StatusCode})");
            } catch {
                Log("[ERROR] Failed to reset gamepad. Is server running?");
            } finally {
                btnResetGamepad.Enabled = true;
                btnResetGamepad.Text = "RESET GAMEPAD";
            }
        };
        this.Controls.Add(btnResetGamepad);

        btnClearLog = new Button();
        btnClearLog.Text = "CLEAR";
        btnClearLog.Location = new Point(140, 342);
        btnClearLog.Size = new Size(80, 28);
        btnClearLog.FlatStyle = FlatStyle.Flat;
        btnClearLog.FlatAppearance.BorderSize = 1;
        btnClearLog.FlatAppearance.BorderColor = Color.FromArgb(60, 60, 60);
        btnClearLog.BackColor = Color.FromArgb(45, 45, 45);
        btnClearLog.ForeColor = Color.FromArgb(200, 200, 200);
        btnClearLog.Font = new Font("Segoe UI", 7, FontStyle.Bold);
        btnClearLog.Click += (s, e) => {
            txtLog.Clear();
        };
        this.Controls.Add(btnClearLog);

        btnEditToken = new Button();
        btnEditToken.Text = "SET TOKEN";
        btnEditToken.Location = new Point(350, 342);
        btnEditToken.Size = new Size(90, 28);
        btnEditToken.FlatStyle = FlatStyle.Flat;
        btnEditToken.FlatAppearance.BorderSize = 1;
        btnEditToken.FlatAppearance.BorderColor = Color.FromArgb(60, 60, 60);
        btnEditToken.BackColor = Color.FromArgb(45, 45, 45);
        btnEditToken.ForeColor = Color.FromArgb(200, 200, 200);
        btnEditToken.Font = new Font("Segoe UI", 7, FontStyle.Bold);
        btnEditToken.Cursor = Cursors.Hand;
        btnEditToken.Click += BtnEditToken_Click;
        this.Controls.Add(btnEditToken);

        btnOpenWeb = new Button();
        btnOpenWeb.Text = "NEURAL LINK UI";
        btnOpenWeb.Location = new Point(445, 342);
        btnOpenWeb.Size = new Size(115, 28);
        btnOpenWeb.FlatStyle = FlatStyle.Flat;
        btnOpenWeb.FlatAppearance.BorderSize = 1;
        btnOpenWeb.FlatAppearance.BorderColor = ColorAccent;
        btnOpenWeb.BackColor = Color.FromArgb(45, 45, 45);
        btnOpenWeb.Font = new Font("Segoe UI", 8, FontStyle.Bold);
        btnOpenWeb.Cursor = Cursors.Hand;
        btnOpenWeb.Click += (s, e) => {
            Process.Start(new ProcessStartInfo("http://localhost:5000") { UseShellExecute = true });
        };
        this.Controls.Add(btnOpenWeb);

        lblIpAddress = new Label();
        lblIpAddress.Location = new Point(20, 65);
        lblIpAddress.Size = new Size(300, 20);
        string localIp = GetLocalIPAddress();
        lblIpAddress.Text = $"ROG_STATION_IP: {localIp}";
        lblIpAddress.ForeColor = Color.FromArgb(150, 150, 150);
        this.Controls.Add(lblIpAddress);

        // Tombol Refresh Driver dengan Logika Otomatisasi
        btnRefreshDriver = new Button();
        btnRefreshDriver.Text = "🔄";
        btnRefreshDriver.Location = new Point(545, 17);
        btnRefreshDriver.Size = new Size(25, 25);
        btnRefreshDriver.FlatStyle = FlatStyle.Flat;
        btnRefreshDriver.FlatAppearance.BorderSize = 0;
        btnRefreshDriver.BackColor = Color.FromArgb(40, 40, 40);
        btnRefreshDriver.ForeColor = Color.White;
        btnRefreshDriver.Cursor = Cursors.Hand;
        btnRefreshDriver.Click += (s, e) => CheckViGEmStatus(triggerAutoStart: true);
        this.Controls.Add(btnRefreshDriver);

        lblViGEmStatus = new Label();
        lblViGEmStatus.Location = new Point(280, 20);
        lblViGEmStatus.Size = new Size(260, 20);
        lblViGEmStatus.Text = "Checking ViGEmBus Status...";
        this.Controls.Add(lblViGEmStatus);

        lnkViGEmDownload = new LinkLabel();
        lnkViGEmDownload.Text = "Download ViGEmBus Driver";
        lnkViGEmDownload.Location = new Point(280, 42);
        lnkViGEmDownload.Size = new Size(200, 20);
        lnkViGEmDownload.LinkColor = ColorAccent;
        lnkViGEmDownload.Visible = false;
        lnkViGEmDownload.LinkClicked += (s, e) => Process.Start(new ProcessStartInfo("https://github.com/ViGEm/ViGEmBus/releases") { UseShellExecute = true });
        this.Controls.Add(lnkViGEmDownload);

        txtLog = new RichTextBox();
        txtLog.Location = new Point(20, 85);
        txtLog.Size = new Size(540, 250);
        txtLog.ReadOnly = true;
        txtLog.BackColor = Color.FromArgb(5, 5, 5);
        txtLog.ForeColor = Color.FromArgb(200, 200, 200); 
        txtLog.BorderStyle = BorderStyle.None;
        txtLog.Font = new Font("Consolas", 9, FontStyle.Regular);
        this.Controls.Add(txtLog);

        // Setup Tray Icon & Menu
        trayMenu = new ContextMenuStrip();
        trayMenu.BackColor = Color.FromArgb(30, 30, 30);
        trayMenu.ForeColor = ColorText;

        var trayOpenItem = new ToolStripMenuItem("Open ROG Control", null, (s, e) => ShowForm()) { Font = new Font("Segoe UI", 9, FontStyle.Bold) };
        trayStartStopItem = new ToolStripMenuItem("Start Engine", null, (s, e) => BtnStartServer_Click(null, EventArgs.Empty));
        trayAdbItem = new ToolStripMenuItem("Initialize ADB", null, (s, e) => BtnSetupAdb_Click(null, EventArgs.Empty));
        var trayResetItem = new ToolStripMenuItem("Reset Gamepad", null, (s, e) => btnResetGamepad.PerformClick());
        var trayExitItem = new ToolStripMenuItem("Exit", null, (s, e) => { _isExiting = true; Application.Exit(); });

        trayMenu.Items.AddRange(new ToolStripItem[] {
            trayOpenItem,
            new ToolStripSeparator(),
            trayStartStopItem,
            trayAdbItem,
            trayResetItem,
            new ToolStripSeparator(),
            trayExitItem
        });

        trayIcon = new NotifyIcon();
        trayIcon.Text = "MyGamepad Launcher";
        // Gunakan icon form jika ada, jika tidak gunakan icon default windows
        trayIcon.Icon = this.Icon ?? SystemIcons.Application;
        trayIcon.ContextMenuStrip = trayMenu;
        trayIcon.MouseDoubleClick += (s, e) => ShowForm();

        // Timer untuk deteksi otomatis HP via ADB
        adbDiscoveryTimer = new System.Windows.Forms.Timer();
        adbDiscoveryTimer.Interval = 3000; // Cek setiap 3 detik
        adbDiscoveryTimer.Tick += AdbDiscoveryTimer_Tick;
        adbDiscoveryTimer.Start();
    }

    private async void AdbDiscoveryTimer_Tick(object? sender, EventArgs e)
    {
        if (string.IsNullOrEmpty(_cachedAdbPath)) _cachedAdbPath = GetAdbPath() ?? string.Empty;
        if (string.IsNullOrEmpty(_cachedAdbPath)) return;

        bool deviceFound = await Task.Run(() =>
        {
            try {
                ProcessStartInfo psi = new ProcessStartInfo(_cachedAdbPath!, "devices") {
                    CreateNoWindow = true,
                    UseShellExecute = false,
                    RedirectStandardOutput = true
                };
                using var proc = Process.Start(psi);
                if (proc == null) return false;
                string output = proc.StandardOutput.ReadToEnd();
                // Mencari baris yang mengandung "\tdevice" (indikasi perangkat siap)
                return output.Contains("\tdevice");
            } catch { return false; }
        });

        if (deviceFound != isDeviceConnectedViaAdb)
        {
            isDeviceConnectedViaAdb = deviceFound;
            if (isDeviceConnectedViaAdb) {
                Log("[ADB] 📱 Android device detected via USB.");
                btnSetupAdb.FlatAppearance.BorderColor = ColorSuccess;
                btnSetupAdb.ForeColor = ColorSuccess;
                System.Media.SystemSounds.Exclamation.Play();

                // Otomatis jalankan Setup ADB jika belum berjalan
                if (btnSetupAdb.Text == "INITIALIZE ADB")
                {
                    Log("[AUTO] Device detected, triggering ADB Port Forwarding...");
                    BtnSetupAdb_Click(btnSetupAdb, EventArgs.Empty);
                }
            } else {
                Log("[ADB] USB device disconnected.");
                btnSetupAdb.FlatAppearance.BorderColor = ColorAccent;
                btnSetupAdb.ForeColor = ColorText;
            }
            UpdateTrayMenuState();
        }
    }

    private string GetLocalIPAddress()
    {
        try
        {
            var host = Dns.GetHostEntry(Dns.GetHostName());
            foreach (var ip in host.AddressList)
            {
                if (ip.AddressFamily == AddressFamily.InterNetwork && !ip.ToString().StartsWith("127."))
                {
                    return ip.ToString();
                }
            }
            return "127.0.0.1";
        }
        catch { return "Unknown"; }
    }

    private string? GetFilePath(string fileName)
    {
        // 1. Cek di folder yang sama dengan Launcher
        string path = Path.Combine(AppDomain.CurrentDomain.BaseDirectory, fileName);
        if (File.Exists(path)) return Path.GetFullPath(path);

        // 2. Cek di folder parent (jika Launcher ada di subfolder \Launcher)
        path = Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "..", fileName);
        if (File.Exists(path)) return Path.GetFullPath(path);

        return null;
    }

    private string? GetAdbPath()
    {
        string? path = GetFilePath(Path.Combine("adb", "adb.exe"));
        return path ?? GetFilePath("adb.exe");
    }

    private void StopAdbSetup()
    {
        try
        {
            if (adbProcess != null && !adbProcess.HasExited)
            {
                adbProcess.Kill(true);
            }

            string? adbPath = GetAdbPath();
            ProcessStartInfo psi = new ProcessStartInfo
            {
                FileName = adbPath ?? "taskkill",
                Arguments = adbPath != null ? "kill-server" : "/F /IM adb.exe /T",
                CreateNoWindow = true,
                UseShellExecute = false
            };
            Process.Start(psi);
            Log("[INFO] ADB setup stopped and rules cleared.");
        }
        catch (Exception ex)
        {
            Log("Error stopping ADB: " + ex.Message);
        }
        btnSetupAdb.Text = "INITIALIZE ADB";
        btnSetupAdb.BackColor = Color.FromArgb(30, 30, 30);
    }

    private void BtnSetupAdb_Click(object? sender, EventArgs e)
    {
        if (btnSetupAdb.Text == "STOP ADB")
        {
            StopAdbSetup();
            return;
        }

        string? adbBatPath = GetFilePath("setup_adb.bat");
        if (adbBatPath == null)
        {
            Log("Error: setup_adb.bat tidak ditemukan di folder aplikasi.");
            return;
        }

        try {
        adbProcess = new Process();
        adbProcess.StartInfo.FileName = adbBatPath;
        adbProcess.StartInfo.WorkingDirectory = Path.GetDirectoryName(adbBatPath);
        adbProcess.StartInfo.UseShellExecute = false;
        adbProcess.StartInfo.RedirectStandardOutput = true;
        adbProcess.StartInfo.RedirectStandardError = true;
        adbProcess.StartInfo.CreateNoWindow = true;
        adbProcess.OutputDataReceived += (s, args) =>
        {
            if (string.IsNullOrEmpty(args.Data)) return;
            
            Log(args.Data);
            
            // Auto-update UI berdasarkan output skrip
            if (args.Data.Contains("[STATUS] CONNECTED")) {
                this.Invoke(() => {
                    btnSetupAdb.BackColor = Color.FromArgb(0, 60, 30); // Dark Green
                    btnSetupAdb.FlatAppearance.BorderColor = ColorSuccess;
                    UpdateTrayMenuState();
                });
            }
        };
        adbProcess.ErrorDataReceived += (s, args) => Log("Error: " + args.Data);
        adbProcess.EnableRaisingEvents = true;
        adbProcess.Exited += (s, args) => 
        { 
            Log($"ADB setup process finished (ExitCode: {adbProcess.ExitCode})."); 
            this.Invoke(() => {
                if (adbProcess.ExitCode != 0) btnSetupAdb.Text = "INITIALIZE ADB";
                UpdateTrayMenuState();
            });
        };

        adbProcess.Start();
        adbProcess.BeginOutputReadLine();
        adbProcess.BeginErrorReadLine();
        btnSetupAdb.Text = "STOP ADB";
        btnSetupAdb.BackColor = Color.FromArgb(80, 20, 20);
        Log("[SYSTEM] Initializing ADB Handshake...");
        UpdateTrayMenuState();
        } catch (Exception ex) {
            Log("[ERROR] Failed to start ADB process: " + ex.Message);
        }
    }

    private void BtnStartServer_Click(object? sender, EventArgs e)
    {
        if (serverProcess != null && !serverProcess.HasExited)
        {
            serverProcess.Kill(true);
            Log("[SYSTEM] Server manually stopped.");
            btnStartServer.Text = "START ENGINE";
            btnStartServer.BackColor = ColorAccent;
            UpdateTrayMenuState();
            return;
        }

        // --- TAMBAHAN: Matikan sisa proses server lama jika ada ---
        try {
            foreach (var proc in Process.GetProcessesByName("MyGamepadServer")) {
                proc.Kill();
                Log("[CLEANUP] Terminating legacy server instance...");
            }
        } catch { }

        string? serverExePath = GetFilePath("MyGamepadServer.exe");
        if (serverExePath == null)
        {
            Log("Error: MyGamepadServer.exe tidak ditemukan di folder aplikasi.");
            return;
        }

        serverProcess = new Process();
        serverProcess.StartInfo.FileName = serverExePath;
        string? workingDir = Path.GetDirectoryName(serverExePath);
        serverProcess.StartInfo.WorkingDirectory = workingDir;

        // Paksa server menggunakan Content Root yang benar agar menemukan wwwroot
        serverProcess.StartInfo.Arguments = $"--contentRoot \"{workingDir ?? ""}\"";

        serverProcess.StartInfo.UseShellExecute = false;
        serverProcess.StartInfo.RedirectStandardOutput = true;
        serverProcess.StartInfo.RedirectStandardError = true;
        serverProcess.StartInfo.CreateNoWindow = true;
        serverProcess.OutputDataReceived += (s, args) => Log(args.Data ?? "");
        serverProcess.ErrorDataReceived += (s, args) => Log("[SERVER ERROR] " + (args.Data ?? ""));
        serverProcess.EnableRaisingEvents = true;
        
        serverProcess.Exited += (s, args) => { 
            Log("[SYSTEM] Server session ended."); 
            this.Invoke(() => {
                btnStartServer.Text = "START ENGINE";
                btnStartServer.BackColor = ColorAccent;
                UpdateTrayMenuState();
            }); 
        };

        serverProcess.Start();
        serverProcess.BeginOutputReadLine();
        serverProcess.BeginErrorReadLine();
        btnStartServer.Text = "STOP ENGINE";
        btnStartServer.BackColor = ColorDanger;
        System.Media.SystemSounds.Asterisk.Play();
        Log($"[INFO] Web Interface available at http://{GetLocalIPAddress()}:5000");
        Log("[SYSTEM] Server engine started successfully.");
        UpdateTrayMenuState();

        // Otomatis hubungkan virtual gamepad setelah server siap (jeda 2 detik)
        _ = Task.Run(async () => {
            await Task.Delay(2000);
            this.Invoke(() => {
                btnResetGamepad.PerformClick();
            });
        });
    }

    private void UpdateTrayMenuState()
    {
        if (trayStartStopItem == null || trayAdbItem == null) return;
        
        if (this.InvokeRequired)
        {
            this.BeginInvoke(new Action(UpdateTrayMenuState));
            return;
        }

        // Sinkronisasi teks menu tray dengan status UI
        trayStartStopItem.Text = btnStartServer.Text == "START ENGINE" ? "Start Engine" : "Stop Engine";
        trayAdbItem.Text = btnSetupAdb.Text == "INITIALIZE ADB" ? "Initialize ADB" : "Stop ADB";
        // Nonaktifkan Reset jika server tidak berjalan
        trayMenu.Items[4].Enabled = (serverProcess != null && !serverProcess.HasExited);
    }

    private void Log(string message)
    {
        if (string.IsNullOrWhiteSpace(message) || this.IsDisposed) return;

        if (this.InvokeRequired)
        {
            try { this.BeginInvoke(new Action<string>(Log), message); } catch { }
        }
        else
        {
            // Tentukan warna berdasarkan konten pesan
            Color logColor = Color.FromArgb(180, 180, 180); // Default Soft Grey
            
            if (message.Contains("[ERROR]", StringComparison.OrdinalIgnoreCase) || message.Contains("[CRITICAL]", StringComparison.OrdinalIgnoreCase)) logColor = ColorDanger;
            else if (message.Contains("[SUCCESS]", StringComparison.OrdinalIgnoreCase) || message.Contains("[CONNECTED]", StringComparison.OrdinalIgnoreCase)) logColor = ColorSuccess;
            else if (message.Contains("[SYSTEM]", StringComparison.OrdinalIgnoreCase) || message.Contains("[HOT-RELOAD]", StringComparison.OrdinalIgnoreCase)) logColor = ColorAccent;
            else if (message.Contains("[WARNING]", StringComparison.OrdinalIgnoreCase)) logColor = Color.FromArgb(255, 165, 0); // Orange
            else if (message.Contains("[INFO]", StringComparison.OrdinalIgnoreCase) || message.Contains("[ADB]", StringComparison.OrdinalIgnoreCase) || message.Contains("[DISCOVERY]", StringComparison.OrdinalIgnoreCase)) logColor = Color.FromArgb(0, 191, 255); // Sky Blue
            else if (message.Contains("http://", StringComparison.OrdinalIgnoreCase)) logColor = Color.Yellow;

            // Tambahkan log baru
            txtLog.SelectionStart = txtLog.TextLength;
            txtLog.SelectionLength = 0;
            txtLog.SelectionColor = logColor;
            txtLog.AppendText($"{DateTime.Now:HH:mm:ss} - {message}{Environment.NewLine}");
            txtLog.SelectionColor = txtLog.ForeColor; // Reset ke default

            // Mencegah memory leak dan lag dengan membatasi jumlah baris log
            if (txtLog.Lines.Length > 500)
            {
                // Hapus 100 baris pertama sekaligus untuk efisiensi performa
                int cutIndex = txtLog.GetFirstCharIndexFromLine(100);
                if (cutIndex > 0)
                {
                    txtLog.Select(0, cutIndex);
                    txtLog.SelectedText = "";
                }
            }

            txtLog.SelectionStart = txtLog.TextLength;
            txtLog.ScrollToCaret();
        }
    }

    private void LoadSecurityToken()
    {
        try {
            string? path = GetFilePath("appsettings.json");
            if (path != null && File.Exists(path)) {
                string json = File.ReadAllText(path);
                using var doc = JsonDocument.Parse(json);
                if (doc.RootElement.TryGetProperty("GamepadSettings", out var settings) &&
                    settings.TryGetProperty("SecurityToken", out var token)) {
                    securityToken = token.GetString() ?? "DefaultSecretToken";
                    Log($"[SYSTEM] Token loaded: {securityToken}");
                }
            }
        } catch { }
    }

    private void SaveSecurityToken(string token)
    {
        try {
            string? path = GetFilePath("appsettings.json");
            if (path == null) {
                // Jika file belum ada, buat di folder server
                string? serverPath = GetFilePath("MyGamepadServer.exe");
                string dir = serverPath != null ? Path.GetDirectoryName(serverPath)! : AppDomain.CurrentDomain.BaseDirectory;
                path = Path.Combine(dir, "appsettings.json");
            }
            
            var configData = new { GamepadSettings = new { SecurityToken = token } };
            string json = JsonSerializer.Serialize(configData, new JsonSerializerOptions { WriteIndented = true });
            File.WriteAllText(path, json);
        } catch (Exception ex) {
            Log("[ERROR] Failed to save token: " + ex.Message);
        }
    }

    private void BtnEditToken_Click(object? sender, EventArgs e)
    {
        using Form prompt = new Form()
        {
            Width = 320, Height = 160, FormBorderStyle = FormBorderStyle.FixedDialog,
            Text = "Security Settings", StartPosition = FormStartPosition.CenterParent,
            BackColor = ColorBackground, ForeColor = ColorText, MaximizeBox = false, MinimizeBox = false
        };

        Label textLabel = new Label() { Left = 20, Top = 20, Text = "New Security Token:", Width = 250, Font = new Font("Segoe UI", 9, FontStyle.Bold) };
        TextBox textBox = new TextBox() { Left = 20, Top = 45, Width = 265, Text = securityToken, BackColor = Color.FromArgb(30, 30, 30), ForeColor = Color.White, BorderStyle = BorderStyle.FixedSingle };
        
        Button confirmation = new Button() { Text = "SAVE", Left = 205, Width = 80, Top = 85, Height = 30, FlatStyle = FlatStyle.Flat, BackColor = ColorAccent, ForeColor = Color.Black };
        confirmation.Font = new Font("Segoe UI", 8, FontStyle.Bold);
        confirmation.Click += (s, ev) => { prompt.DialogResult = DialogResult.OK; prompt.Close(); };
        
        prompt.Controls.Add(textBox);
        prompt.Controls.Add(confirmation);
        prompt.Controls.Add(textLabel);
        prompt.AcceptButton = confirmation;

        if (prompt.ShowDialog() == DialogResult.OK)
        {
            string input = textBox.Text.Trim();
            if (!string.IsNullOrEmpty(input))
            {
                securityToken = input;
                SaveSecurityToken(securityToken);
                Log($"[SYSTEM] Security Token updated to: {securityToken}");
            }
        }
    }
}
