package com.example.mygamepadclient;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import android.app.AlertDialog;
import android.Manifest;
import android.content.pm.PackageManager;
import androidx.core.content.ContextCompat;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.BroadcastReceiver;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.content.IntentFilter;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.graphics.RenderEffect;
import android.view.ViewGroup;
import android.view.LayoutInflater;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.widget.ListAdapter;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.os.PowerManager;
import android.view.animation.Animation;
import android.view.animation.AnimationUtils;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.GridView;
import android.widget.ArrayAdapter;
import androidx.constraintlayout.widget.ConstraintLayout;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.RelativeLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.view.WindowInsets;
import java.net.SocketTimeoutException;
import android.view.WindowInsetsController;
import android.os.Build;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.appcompat.app.AppCompatActivity;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.NetworkInterface;
import java.net.InterfaceAddress;
import java.util.Enumeration;
import java.util.ArrayList;
import java.util.HashSet;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends AppCompatActivity {
    private ExecutorService executor = Executors.newFixedThreadPool(4);
    private android.os.Handler heartbeatHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final long HEARTBEAT_INTERVAL_MS = 5000;
    private static final long RECONNECT_INTERVAL_MS = 2000; // Interval lebih cepat saat mencoba menyambung kembali
    private OkHttpClient okHttpClient = new OkHttpClient();
    private WebSocket webSocket;
    private String serverUrl;
    private SharedPreferences prefs;
    private ConstraintLayout mainLayout;
    private RelativeLayout gamepadArea;
    private ImageView wallpaperView;
    private List<View> gameControls = new ArrayList<>();
    private List<View> selectedControls = new ArrayList<>();
    private boolean isEditMode = false;
    private boolean isMultiSelectMode = false;
    private boolean isDiscovering = false;
    private boolean isConnected = false;
    private String currentTheme = "Xbox 360";
    private boolean isMouseMode = false;
    private boolean isActivityResumed = false;
    private String currentProfile = "Default";

    // Throttling variables
    private long lastLeftSendTime = 0, lastRightSendTime = 0;
    private static final int AXIS_THROTTLE_MS = 16; // ~60fps target
    private float lastLx = 0, lastLy = 0, lastRx = 0, lastRy = 0;
    private static final float AXIS_THRESHOLD = 0.01f; // Lebih sensitif dan presisi
    private boolean isScrolling = false;
    private float lastScrollY = 0;
    private boolean wasTwoFingerTap = false;
    private float lastTouchX, lastTouchY;
    private long touchDownTime;
    private long lastUpTime = 0;
    private float lastUpX = 0, lastUpY = 0;
    private boolean isDragging = false;
    private float touchDownX, touchDownY;
    private static final int TAP_TIMEOUT = 200; // ms
    private static final int DOUBLE_TAP_TIMEOUT = 300; // ms
    private static final float TAP_THRESHOLD = 10f; // pixels
    private static final float MOUSE_SENSITIVITY = 1.2f;
    private float remainderX = 0, remainderY = 0;
    private static final float ACCELERATION_RATE = 0.08f; // Semakin tinggi, semakin kuat akselerasinya
    private static final float MAX_ACCELERATION = 3.5f;   // Batas maksimal pengali kecepatan

    private final ActivityResultLauncher<String[]> wallpaperPickerLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(),
            uri -> {
                if (uri != null) {
                    try {
                        getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        prefs.edit().putString("wallpaper_" + currentTheme, uri.toString()).apply();
                        updateWallpaper();
                    } catch (Exception e) {
                        Toast.makeText(this, "Failed to set wallpaper", Toast.LENGTH_SHORT).show();
                    }
                }
            });

    private static final int TAG_ID = R.id.TAG_ID;
    private static final int TAG_OFFSET = R.id.TAG_OFFSET;
    private static final int TAG_GROUP = R.id.TAG_GROUP;

    private final ActivityResultLauncher<String> requestPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                if (isGranted) {
                    startAutoDiscovery();
                } else {
                    Toast.makeText(this, "Permission is required for auto-discovery.", Toast.LENGTH_LONG).show();
                    initWebSocket(); // Fallback ke alamat IP terakhir jika izin ditolak
                }
            });

    private void checkLocationPermissionAndDiscover() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Android 13+ menggunakan NEARBY_WIFI_DEVICES
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED) {
                startAutoDiscovery();
            } else {
                requestPermissionLauncher.launch(Manifest.permission.NEARBY_WIFI_DEVICES);
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            // Versi lama tetap butuh lokasi
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                startAutoDiscovery();
            } else {
                requestPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION);
            }
        } else {
            startAutoDiscovery();
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        
        mainLayout = findViewById(R.id.main_layout);
        gamepadArea = findViewById(R.id.gamepad_area);
        wallpaperView = findViewById(R.id.wallpaper_view);
        prefs = getSharedPreferences("GamepadProfiles", MODE_PRIVATE);
        serverUrl = prefs.getString("server_url", "http://192.168.1.100:5000");

        initUI();
        setupFullScreen();
        
        // Register listener untuk status layar (Battery Optimization)
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(screenStateReceiver, filter);

        // Register listener untuk perubahan Wi-Fi
        registerReceiver(wifiStateReceiver, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));

        gamepadArea.post(() -> {
            loadProfile(currentProfile);
            updateWallpaper();
            checkLocationPermissionAndDiscover();
        });
    }

    private boolean isWifiConnected() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Network network = cm.getActiveNetwork();
            if (network == null) return false;
            NetworkCapabilities capabilities = cm.getNetworkCapabilities(network);
            return capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        } else {
            android.net.NetworkInfo info = cm.getActiveNetworkInfo();
            return info != null && info.isConnected() && info.getType() == ConnectivityManager.TYPE_WIFI;
        }
    }

    private void startAutoDiscovery() {
        if (!isWifiConnected()) {
            runOnUiThread(() -> {
                updateConnectionUI(false);
                TextView statusTxt = findViewById(R.id.txtConnectionStatus);
                if (statusTxt != null) statusTxt.setText("Wi-Fi not connected.");
            });
            return;
        }

        executor.execute(() -> {
            runOnUiThread(() -> {
                TextView statusTxt = findViewById(R.id.txtConnectionStatus);
                if (statusTxt != null) statusTxt.setText("Searching for PC Server...");
            });

            try (DatagramSocket socket = new DatagramSocket()) {
                socket.setBroadcast(true);
                socket.setSoTimeout(3500); // Timeout setelah 3.5 detik agar tidak hang

                byte[] sendData = "GAMEPAD_QUERY".getBytes();
                DatagramPacket sendPacket = new DatagramPacket(
                        sendData, sendData.length, 
                        InetAddress.getByName("255.255.255.255"), 5001
                );

                socket.send(sendPacket);
                
                byte[] receiveBuf = new byte[1024];
                DatagramPacket receivePacket = new DatagramPacket(receiveBuf, receiveBuf.length);
                socket.receive(receivePacket);

                String message = new String(receivePacket.getData(), 0, receivePacket.getLength());
                if (message.equals("GAMEPAD_RESPONSE")) {
                    String discoveredIp = receivePacket.getAddress().getHostAddress();
                    serverUrl = "http://" + discoveredIp + ":5000";
                    
                    runOnUiThread(() -> {
                        prefs.edit().putString("server_url", serverUrl).apply();
                        Toast.makeText(this, "Server found: " + discoveredIp, Toast.LENGTH_SHORT).show();
                        initWebSocket();
                    });
                }
            } catch (SocketTimeoutException e) {
                runOnUiThread(() -> {
                    Toast.makeText(this, "PC Server not found (Timeout).", Toast.LENGTH_SHORT).show();
                    initWebSocket(); 
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    initWebSocket(); // Tetap coba koneksi terakhir jika discovery gagal
                });
            }
        });
    }

    private void initWebSocket() {
        if (webSocket != null) {
            try { webSocket.cancel(); } catch (Exception e) {}
        }
        
        // Ambil token dari preferensi (default harus sama dengan server)
        String token = prefs.getString("security_token", "DefaultSecretToken");
        
        String currentUrl = serverUrl != null ? serverUrl : "http://127.0.0.1:5000";
        String wsUrl = currentUrl.replace("http://", "ws://") + "/ws?tkn=" + token;
        
        try {
            Request request = new Request.Builder().url(wsUrl).build();
            webSocket = okHttpClient.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onOpen(WebSocket ws, okhttp3.Response response) {
                isConnected = true;
                runOnUiThread(() -> updateConnectionUI(true));
            }

            @Override
            public void onClosed(WebSocket ws, int code, String reason) {
                isConnected = false;
                runOnUiThread(() -> updateConnectionUI(false));
            }

            @Override
            public void onFailure(WebSocket ws, Throwable t, okhttp3.Response response) {
                isConnected = false;
                runOnUiThread(() -> updateConnectionUI(false));
            }
            });
        } catch (Exception e) {
            isConnected = false;
        }
    }

    private final BroadcastReceiver screenStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                // Hentikan heartbeat segera saat layar mati
                heartbeatHandler.removeCallbacks(heartbeatRunnable);
            } else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                // Jalankan kembali jika aplikasi sedang aktif di depan
                if (isActivityResumed) {
                    heartbeatHandler.removeCallbacks(heartbeatRunnable);
                    heartbeatHandler.post(heartbeatRunnable);
                }
            }
        }
    };

    private final BroadcastReceiver wifiStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (isWifiConnected() && isActivityResumed) {
                // Beri jeda 1 detik agar koneksi IP stabil sebelum discovery
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                    if (!isConnected) {
                        startAutoDiscovery();
                    }
                }, 1500);
            }
        }
    };

    private Runnable heartbeatRunnable = new Runnable() {
        @Override
        public void run() {
            // Cek apakah layar aktif sebelum melakukan hit ke server
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) {
                return; // Berhenti melakukan loop jika layar mati
            }

            if (!isConnected) {
                initWebSocket(); // Coba re-koneksi WebSocket jika terputus
            } else {
                performSilentCheck(); // Tetap lakukan health check ringan
            }
            // Gunakan interval reconnect jika status saat ini terputus
            heartbeatHandler.postDelayed(this, isConnected ? HEARTBEAT_INTERVAL_MS : RECONNECT_INTERVAL_MS);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        isActivityResumed = true;
        
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null && pm.isInteractive()) {
            heartbeatHandler.removeCallbacks(heartbeatRunnable);
            heartbeatHandler.post(heartbeatRunnable);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        isActivityResumed = false;
        heartbeatHandler.removeCallbacks(heartbeatRunnable);
    }

    private void setupFullScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.systemBars());
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            setupFullScreen();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            unregisterReceiver(screenStateReceiver);
            unregisterReceiver(wifiStateReceiver);
        } catch (Exception ignored) {}
        
        if (executor != null) executor.shutdownNow();
    }

    private void initUI() {
        // Connect Button & Status
        findViewById(R.id.btnConnect).setOnClickListener(v -> testConnection());
        
        // Menu Handle
        findViewById(R.id.btnMenuHandle).setOnClickListener(v -> {
            View panel = findViewById(R.id.menu_panel);
            View overlay = findViewById(R.id.blur_overlay);
            
            if (panel.getVisibility() == View.GONE) {
                // Buka Menu
                panel.setVisibility(View.VISIBLE);
                overlay.setVisibility(View.VISIBLE);
                gamepadArea.setEnabled(false); // Blokir input ke gamepad
                
                panel.startAnimation(AnimationUtils.loadAnimation(this, R.anim.slide_in_right));
                overlay.startAnimation(AnimationUtils.loadAnimation(this, R.anim.fade_in));
                
                // Efek Blur untuk Android 12+
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    gamepadArea.setLayerType(View.LAYER_TYPE_HARDWARE, null);
                    gamepadArea.setRenderEffect(RenderEffect.createBlurEffect(10f, 10f, Shader.TileMode.CLAMP));
                }
            } else {
                // Tutup Menu
                Animation slideOut = AnimationUtils.loadAnimation(this, R.anim.slide_out_right);
                Animation fadeOut = AnimationUtils.loadAnimation(this, R.anim.fade_out);
                
                slideOut.setAnimationListener(new Animation.AnimationListener() {
                    @Override public void onAnimationStart(Animation animation) {}
                    @Override public void onAnimationRepeat(Animation animation) {}
                    @Override
                    public void onAnimationEnd(Animation animation) {
                        panel.setVisibility(View.GONE);
                        overlay.setVisibility(View.GONE);
                        gamepadArea.setEnabled(true); // Aktifkan kembali input
                    }
                });
                
                panel.startAnimation(slideOut);
                overlay.startAnimation(fadeOut);

                // Matikan efek blur
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    gamepadArea.setRenderEffect(null);
                    gamepadArea.setLayerType(View.LAYER_TYPE_NONE, null);
                }
            }
        });

        // Tutup menu jika overlay diklik
        findViewById(R.id.blur_overlay).setOnClickListener(v -> findViewById(R.id.btnMenuHandle).performClick());
        setupTouchpadLogic();
        // Edit Mode Toggle
        findViewById(R.id.btnEditMode).setOnClickListener(v -> {
            isEditMode = !isEditMode;
            selectedControls.clear(); // Bersihkan seleksi saat ganti mode
            Toast.makeText(this, isEditMode ? "EDIT MODE: ON" : "EDIT MODE: OFF", Toast.LENGTH_SHORT).show();
            refreshControlVisuals();
            
            // Update status slider berdasarkan status Edit Mode
            updateEditSlidersStatus();
        });

        // Save & Reset
        findViewById(R.id.btnSave).setOnClickListener(v -> saveProfile(currentProfile));
        findViewById(R.id.btnReset).setOnClickListener(v -> {
            new AlertDialog.Builder(this)
                .setTitle("FACTORY RESET")
                .setIcon(android.R.drawable.ic_dialog_alert)
                .setMessage("Reset layout to default ROG profile?")
                .setPositiveButton("Yes", (d, w) -> createDefaultLayout()).setNegativeButton("No", null).show();
        });

        // Advanced Menu
        findViewById(R.id.btnAdvanced).setOnClickListener(v -> showAdvancedMenu());

        // SeekBars for Size & Alpha
        SeekBar seekSize = findViewById(R.id.seekSize);
        SeekBar seekAlpha = findViewById(R.id.seekAlpha);
        SeekBar seekDeadzone = findViewById(R.id.seekDeadzone);

        seekSize.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (isEditMode && !selectedControls.isEmpty() && fromUser) {
                    for (View v : selectedControls) {
                        // Normalisasi scale factor
                        int multiplier = (v instanceof JoystickView) ? 8 : 4;
                        int size = progress * multiplier;
                        if (size < 50) size = 50;

                        v.getLayoutParams().width = size;
                        v.getLayoutParams().height = size;
                        v.requestLayout();
                    }
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        seekAlpha.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (isEditMode && !selectedControls.isEmpty() && fromUser) {
                    for (View v : selectedControls) {
                        v.setAlpha(progress / 100f);
                    }
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        if (seekDeadzone != null) {
            // Load nilai terakhir dari prefs (default 15%)
            float currentDz = prefs.getFloat("setting_deadzone", 0.15f);
            seekDeadzone.setProgress((int) (currentDz * 100));
            
            seekDeadzone.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser) {
                        float val = progress / 100f;
                        prefs.edit().putFloat("setting_deadzone", val).apply();
                        // Terapkan ke semua joystick yang ada di layar
                        for (View v : gameControls) {
                            if (v instanceof JoystickView) ((JoystickView) v).setDeadzone(val);
                        }
                    }
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) {}
            });
        }

        // Inisialisasi status awal slider (mati jika bukan edit mode)
        updateEditSlidersStatus();

        // Theme Spinner
        Spinner themeSpinner = findViewById(R.id.spinnerTheme);
        if (themeSpinner != null) {
            String[] themes = {"Xbox 360", "MOBA (Mobile Legends)", "FPS (PUBG/FF)"};
            ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, themes);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            themeSpinner.setAdapter(adapter);
            themeSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    String selectedTheme = themes[position].split(" ")[0]; // Ambil kata pertama
                    if (!selectedTheme.equals(currentTheme)) {
                        currentTheme = selectedTheme;
                        loadProfile("Default"); // Load default profile untuk tema tersebut
                        updateWallpaper();
                    }
                }
                @Override public void onNothingSelected(AdapterView<?> parent) {}
            });
        }

        // Connection Type Spinner
        Spinner spinner = findViewById(R.id.spinnerConnectionType);
        if (spinner != null) {
            String[] connectionTypes = {"Wi-Fi Mode", "USB (ADB) Mode"};
            ArrayAdapter<String> connAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, connectionTypes);
            connAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spinner.setAdapter(connAdapter);

            spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    if (position == 1) { // ADB Mode
                        serverUrl = "http://127.0.0.1:5000";
                        testConnection();
                    } else {
                        serverUrl = prefs.getString("server_url", "http://192.168.1.100:5000");
                    }
                }
                @Override public void onNothingSelected(AdapterView<?> parent) {}
            });
        }
    }

    private void updateEditSlidersStatus() {
        SeekBar seekSize = findViewById(R.id.seekSize);
        SeekBar seekAlpha = findViewById(R.id.seekAlpha);
        SeekBar seekDeadzone = findViewById(R.id.seekDeadzone);

        int visibility = isEditMode ? View.VISIBLE : View.GONE;

        if (seekSize != null) {
            seekSize.setEnabled(isEditMode);
            seekSize.setVisibility(visibility);
        }
        if (seekAlpha != null) {
            seekAlpha.setEnabled(isEditMode);
            seekAlpha.setVisibility(visibility);
        }
        if (seekDeadzone != null) {
            seekDeadzone.setEnabled(isEditMode);
            seekDeadzone.setVisibility(visibility);
        }
    }

    private void testConnection() {
        executeConnectionCheck(true);
    }

    private void performSilentCheck() {
        executeConnectionCheck(false);
    }

    private void executeConnectionCheck(boolean showToast) {
        executor.execute(() -> {
            boolean ok = checkHealth(serverUrl);
            runOnUiThread(() -> {
                if (isConnected != ok) {
                    isConnected = ok;
                    updateConnectionUI(ok);
                    if (showToast) {
                        Toast.makeText(this, ok ? "Connected!" : "Failed to connect", Toast.LENGTH_SHORT).show();
                    }
                }
            });
        });
    }

    private void updateConnectionUI(boolean ok) {
        View dot = findViewById(R.id.viewStatusDot);
        TextView statusTxt = findViewById(R.id.txtConnectionStatus);
        if (dot != null) dot.setBackgroundResource(ok ? R.drawable.status_dot_green : R.drawable.status_dot_red);
        if (statusTxt != null) statusTxt.setText(ok ? "Connected: " + serverUrl : "Disconnected. Retrying...");
    }

    // Kelas pembantu untuk item menu
    private static class AdvancedMenuItem {
        String text;
        int iconRes;
        boolean isHeader;
        int actionId;

        AdvancedMenuItem(String text, int iconRes, int actionId) {
            this.text = text; this.iconRes = iconRes; this.isHeader = false; this.actionId = actionId;
        }
        AdvancedMenuItem(String text) {
            this.text = text; this.isHeader = true;
        }
    }

    private void showAdvancedMenu() {
        List<AdvancedMenuItem> menuItems = new ArrayList<>();
        
        menuItems.add(new AdvancedMenuItem("🛠️ Editor Tools"));
        menuItems.add(new AdvancedMenuItem("Add New Button", android.R.drawable.ic_input_add, 1));
        menuItems.add(new AdvancedMenuItem("Add New Analog Stick", android.R.drawable.ic_menu_compass, 2));
        menuItems.add(new AdvancedMenuItem(isMouseMode ? "Disable Mouse Mode" : "Enable Mouse Mode (Touchpad)", android.R.drawable.ic_menu_mylocation, 14));
        menuItems.add(new AdvancedMenuItem("Remote Keyboard", android.R.drawable.ic_menu_edit, 15));
        menuItems.add(new AdvancedMenuItem("Manage Profiles", android.R.drawable.ic_menu_save, 13));
        menuItems.add(new AdvancedMenuItem(isMultiSelectMode ? "Disable Multi-Select" : "Enable Multi-Select", android.R.drawable.ic_menu_agenda, 3));
        menuItems.add(new AdvancedMenuItem("Remove Selected Controls", android.R.drawable.ic_menu_delete, 4));

        menuItems.add(new AdvancedMenuItem("🌐 Connection Settings"));
        menuItems.add(new AdvancedMenuItem("Change PC IP Address", android.R.drawable.ic_menu_mylocation, 6));
        menuItems.add(new AdvancedMenuItem("Change Security Token", android.R.drawable.ic_lock_lock, 7));

        menuItems.add(new AdvancedMenuItem("🎨 Personalization"));
        menuItems.add(new AdvancedMenuItem("Change Layout Wallpaper", android.R.drawable.ic_menu_gallery, 9));

        menuItems.add(new AdvancedMenuItem("💾 Data & Backup"));
        menuItems.add(new AdvancedMenuItem("Export Layout (Clipboard)", android.R.drawable.ic_menu_share, 11));
        menuItems.add(new AdvancedMenuItem("Import Layout (Clipboard)", android.R.drawable.ic_menu_set_as, 12));

        ListAdapter adapter = new ArrayAdapter<AdvancedMenuItem>(this, 0, menuItems) {
            private static final int TYPE_HEADER = 0;
            private static final int TYPE_ITEM = 1;

            @Override
            public int getViewTypeCount() { return 2; }

            @Override
            public int getItemViewType(int position) {
                return getItem(position).isHeader ? TYPE_HEADER : TYPE_ITEM;
            }

            @Override
            public boolean isEnabled(int position) {
                return !getItem(position).isHeader;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                AdvancedMenuItem item = getItem(position);
                if (item.isHeader) {
                    if (convertView == null) {
                        convertView = getLayoutInflater().inflate(R.layout.dialog_header_item, parent, false);
                    }
                    TextView tv = convertView.findViewById(R.id.header_text);
                    tv.setText(item.text);
                } else {
                    if (convertView == null) {
                        convertView = getLayoutInflater().inflate(R.layout.dialog_item_with_icon, parent, false);
                    }
                    ImageView icon = convertView.findViewById(R.id.item_icon);
                    TextView text = convertView.findViewById(R.id.item_text);
                    icon.setImageResource(item.iconRes);
                    text.setText(item.text);
                }
                return convertView;
            }
        };

        new AlertDialog.Builder(this)
            .setTitle("Advanced Settings & Tools")
            .setAdapter(adapter, (d, w) -> {
                AdvancedMenuItem item = menuItems.get(w);
                switch(item.actionId) {
                    case 1: promptAddButton(); break;
                    case 2: promptAddAnalog(); break;
                    case 3:
                        isMultiSelectMode = !isMultiSelectMode;
                        Toast.makeText(this, "Multi-Select " + (isMultiSelectMode ? "Enabled" : "Disabled"), Toast.LENGTH_SHORT).show();
                        refreshControlVisuals();
                        break;
                    case 4:
                        if (selectedControls.isEmpty()) {
                            Toast.makeText(this, "No controls selected!", Toast.LENGTH_SHORT).show();
                        } else {
                            for (View v : selectedControls) {
                                gamepadArea.removeView(v); gameControls.remove(v);
                            }
                            selectedControls.clear();
                            Toast.makeText(this, "Controls removed.", Toast.LENGTH_SHORT).show();
                        }
                        break;
                    case 6: promptServerIp(); break;
                    case 7: promptSecurityToken(); break;
                    case 9: wallpaperPickerLauncher.launch(new String[]{"image/*"}); break;
                    case 11: exportProfileToClipboard(); break;
                    case 12: importProfileFromClipboard(); break;
                    case 13: showProfileManager(); break;
                    case 14: 
                        isMouseMode = !isMouseMode;
                        gamepadArea.setAlpha(isMouseMode ? 0.3f : 1.0f);
                        Toast.makeText(this, isMouseMode ? "Mouse Mode Active" : "Gamepad Mode Active", Toast.LENGTH_SHORT).show();
                        break;
                    case 15: showKeyboardDialog(); break;
                }
            }).show();
    }

    private void promptAddButton() {
        // Definisi Kategori
        final String[] categories = {"Action (ABXY)", "D-Pad (Individual)", "D-Pad Pack (8 Dir)", "Shoulders & Triggers", "Menu & System", "Stick Clicks"};
        
        // Mapping Ikon untuk tiap kategori
        final int[] categoryIcons = {
            android.R.drawable.ic_menu_edit,       // Action
            android.R.drawable.ic_menu_directions, // D-Pad
            android.R.drawable.ic_input_add,       // D-Pad Pack
            android.R.drawable.ic_menu_set_as,     // Shoulders
            android.R.drawable.ic_menu_info_details, // Menu
            android.R.drawable.ic_menu_compass     // Stick Clicks
        };
        
        final String[][] catLabels = {
            {"A (B0)", "B (B1)", "X (B2)", "Y (B3)"},
            {"UP (B12)", "UP-RIGHT", "RIGHT (B15)", "DOWN-RIGHT", "DOWN (B13)", "DOWN-LEFT", "LEFT (B14)", "UP-LEFT"},
            {}, // Kosong karena D-Pad Pack adalah aksi langsung
            {"LB (B4)", "RB (B5)", "LT (B6)", "RT (B7)"},
            {"SELECT (B8)", "START (B9)", "HOME (B16)"},
            {"L3 (B10)", "R3 (B11)"}
        };
        
        final String[][] catIds = {
            {"B0", "B1", "B2", "B3"},
            {"B12", "B12,B15", "B15", "B13,B15", "B13", "B13,B14", "B14", "B12,B14"},
            {},
            {"B4", "B5", "B6", "B7"},
            {"B8", "B9", "B16"},
            {"B10", "B11"}
        };

        Set<String> usedIds = new HashSet<>();
        for (View v : gameControls) {
            Object tag = v.getTag(TAG_ID);
            if (tag != null) usedIds.add(tag.toString());
        }

        // Inflate view grid kustom
        View gridLayout = getLayoutInflater().inflate(R.layout.dialog_grid_layout, null);
        GridView gridView = gridLayout.findViewById(R.id.grid_view);

        // Membuat Adapter Kustom
        ListAdapter adapter = new ArrayAdapter<String>(this, R.layout.dialog_item_with_icon, R.id.item_text, categories) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View view = super.getView(position, convertView, parent);
                ImageView icon = view.findViewById(R.id.item_icon);
                TextView text = view.findViewById(R.id.item_text);
                icon.setImageResource(categoryIcons[position]);
                text.setText(categories[position]);
                return view;
            }
        };

        gridView.setAdapter(adapter);

        final AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("Pilih Kategori Tombol")
            .setView(gridLayout)
            .create();

        gridView.setOnItemClickListener((parent, view, catIdx, id) -> {
            dialog.dismiss();
            
            // Logika khusus untuk D-Pad Pack (Index 2)
            if (catIdx == 2) {
                float cx = mainLayout.getWidth() / 2f;
                float cy = mainLayout.getHeight() / 2f;
                int s = 160; // ukuran tombol lebih besar sedikit agar pas
                float d = s * 1.05f; // Jarak offset yang presisi
                String groupId = "dpad_" + System.currentTimeMillis();

                // Cek tombol mana saja yang belum ada
                String[] pIds = {"B12", "B12,B15", "B15", "B13,B15", "B13", "B13,B14", "B14", "B12,B14"};
                String[] pLabels = {"UP", "UR", "RIGHT", "DR", "DOWN", "DL", "LEFT", "UL"};
                // Posisi: UP, UR, RIGHT, DR, DOWN, DL, LEFT, UL (Clockwise)
                float[][] pos = { {0, -d}, {d, -d}, {d, 0}, {d, d}, {0, d}, {-d, d}, {-d, 0}, {-d, -d} };

                int addedCount = 0;
                for (int i = 0; i < pIds.length; i++) {
                    if (!usedIds.contains(pIds[i])) {
                        View newBtn = addNewButton(pLabels[i], pIds[i], cx + pos[i][0] - s/2f, cy + pos[i][1] - s/2f, s, 0.8f);
                        newBtn.setTag(TAG_GROUP, groupId);
                        addedCount++;
                    }
                }
                
                if (addedCount > 0) Toast.makeText(this, "Added " + addedCount + " directional buttons.", Toast.LENGTH_SHORT).show();
                else Toast.makeText(this, "All directional buttons already exist.", Toast.LENGTH_SHORT).show();
                return;
            }

                List<String> availLabels = new ArrayList<>();
                List<String> availIds = new ArrayList<>();

                // Filter tombol dalam kategori terpilih yang belum digunakan
                for (int i = 0; i < catIds[catIdx].length; i++) {
                    if (!usedIds.contains(catIds[catIdx][i])) {
                        availLabels.add(catLabels[catIdx][i]);
                        availIds.add(catIds[catIdx][i]);
                    }
                }

                if (availIds.isEmpty()) {
                    Toast.makeText(this, "Semua tombol di kategori ini sudah digunakan.", Toast.LENGTH_SHORT).show();
                } else {
                    new AlertDialog.Builder(this)
                        .setTitle(categories[catIdx])
                        .setItems(availLabels.toArray(new String[0]), (d, w) -> {
                            addNewButton(availLabels.get(w).split(" ")[0], availIds.get(w), 
                                         mainLayout.getWidth()/2f - 90, mainLayout.getHeight()/2f - 90, 180, 0.8f);
                        }).show();
                }
        });

        dialog.show();
    }

    private void promptAddAnalog() {
        final String[] options = {"Left Stick", "Right Stick"};
        final String[] names = {"Left", "Right"};
        List<String> availableOptions = new ArrayList<>();
        List<String> availableNames = new ArrayList<>();
        Set<String> usedNames = new HashSet<>();

        for (View v : gameControls) {
            Object tag = v.getTag(TAG_ID);
            if (tag != null) usedNames.add(tag.toString());
        }

        for (int i = 0; i < names.length; i++) {
            if (!usedNames.contains(names[i])) {
                availableOptions.add(options[i]);
                availableNames.add(names[i]);
            }
        }

        if (availableNames.isEmpty()) {
            Toast.makeText(this, "Semua analog sudah ada di layout!", Toast.LENGTH_SHORT).show();
            return;
        }

        new AlertDialog.Builder(this)
            .setTitle("Pilih Analog (Tersedia)")
            .setItems(availableOptions.toArray(new String[0]), (d, w) -> {
                addNewAnalog(availableNames.get(w), mainLayout.getWidth()/2f - 225, mainLayout.getHeight()/2f - 225, 450, 0.8f);
            }).show();
    }

    private View addNewButton(String label, String id, float x, float y, int size, float alpha) {
        // Membuat kontainer RelativeLayout
        RelativeLayout container = new RelativeLayout(this);
        container.setLayoutParams(new RelativeLayout.LayoutParams(size, size));
        container.setX(x); container.setY(y);
        container.setAlpha(alpha);
        container.setTag(TAG_ID, id);

        // Tombol Utama
        Button btn = new Button(this);
        btn.setText(label);
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, size * 0.12f);
        btn.setTypeface(null, android.graphics.Typeface.BOLD);
        btn.setPadding(0, 0, 0, 0);
        btn.setBackgroundColor(Color.TRANSPARENT); // Background pindah ke kontainer
        btn.setClickable(false); // Biarkan kontainer yang menangani sentuhan
        btn.setFocusable(false);
        
        RelativeLayout.LayoutParams btnParams = new RelativeLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        container.addView(btn, btnParams);

        // Label ID Kecil (Pojok Kanan Atas)
        TextView idTxt = new TextView(this);
        idTxt.setText(id.split(",")[0]); // Hanya ambil ID pertama jika diagonal
        idTxt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8);
        idTxt.setTextColor(Color.parseColor("#AAFFFFFF"));
        idTxt.setPadding(0, 10, 15, 0);
        idTxt.setClickable(false);
        idTxt.setVisibility(isEditMode ? View.VISIBLE : View.GONE);
        
        RelativeLayout.LayoutParams idParams = new RelativeLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        idParams.addRule(RelativeLayout.ALIGN_PARENT_TOP);
        idParams.addRule(RelativeLayout.ALIGN_PARENT_END);
        container.addView(idTxt, idParams);
        container.setBackground(getModernButtonDrawable(getButtonColorById(id)));

        // Pasang touch listener pada container
        container.setOnTouchListener((v, e) -> handleTouch(v, e, (String)v.getTag(TAG_ID), false));
        
        gamepadArea.addView(container);
        gameControls.add(container);
        return container;
    }

    private void addNewAnalog(String name, float x, float y, int size, float alpha) {
        JoystickView joy = new JoystickView(this);
        joy.setLayoutParams(new RelativeLayout.LayoutParams(size, size));
        joy.setX(x); joy.setY(y);
        joy.setTag(TAG_ID, name);
        joy.setAlpha(alpha);
        // Terapkan deadzone global saat ini
        joy.setDeadzone(prefs.getFloat("setting_deadzone", 0.15f));
        joy.setJoystickListener((xP, yP, id) -> {
            if (!isEditMode && isConnected) {
                boolean isLeft = name.equals("Left");
                long now = System.currentTimeMillis();
                long lastTime = isLeft ? lastLeftSendTime : lastRightSendTime;
                float diffX = Math.abs(xP - (isLeft ? lastLx : lastRx));
                float diffY = Math.abs(yP - (isLeft ? lastLy : lastRy));

                // Kirim jika perubahan besar, interval waktu terpenuhi, ATAU jika nilai kembali ke 0 (reset)
                if (diffX > AXIS_THRESHOLD || diffY > AXIS_THRESHOLD || (now - lastTime) > AXIS_THROTTLE_MS || (xP == 0 && yP == 0)) {
                    sendJoystickInput(isLeft ? "Left" : "Right", xP, yP);
                    if (isLeft) { lastLx = xP; lastLy = yP; lastLeftSendTime = now; } 
                    else { lastRx = xP; lastRy = yP; lastRightSendTime = now; }
                }
            }
        });
        joy.setOnTouchListener((v, e) -> handleTouch(v, e, name, true));
        gamepadArea.addView(joy);
        gameControls.add(joy);
    }

    private boolean handleTouch(View v, MotionEvent e, String id, boolean isJoy) {
        if (isEditMode) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                Object groupId = v.getTag(TAG_GROUP);
                boolean wasAlreadySelected = selectedControls.contains(v);

                if (isMultiSelectMode) {
                    if (wasAlreadySelected) {
                        selectedControls.remove(v);
                    } else {
                        if (groupId != null) {
                            for (View c : gameControls) if (groupId.equals(c.getTag(TAG_GROUP))) selectedControls.add(c);
                        } else {
                            selectedControls.add(v);
                        }
                    }
                } else {
                    if (!wasAlreadySelected) {
                        selectedControls.clear();
                        if (groupId != null) {
                            for (View c : gameControls) if (groupId.equals(c.getTag(TAG_GROUP))) selectedControls.add(c);
                        } else {
                            selectedControls.add(v);
                        }
                    }
                }

                // Visual Update & Z-Order (Bawa ke depan)
                refreshControlVisuals();
                for (View sel : selectedControls) {
                    sel.bringToFront();
                    sel.setTag(TAG_OFFSET, new float[]{sel.getX() - e.getRawX(), sel.getY() - e.getRawY()});
                }
                
                // Feedback getaran saat seleksi
                if (!selectedControls.isEmpty()) {
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                }
                gamepadArea.invalidate();
                
                // Update sliders to match selected control
                SeekBar seekSize = findViewById(R.id.seekSize);
                SeekBar seekAlpha = findViewById(R.id.seekAlpha);
                seekSize.setProgress(v.getLayoutParams().width / (v instanceof JoystickView ? 6 : 3));
                seekAlpha.setProgress((int)(v.getAlpha() * 100));
                
            } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                for (View sel : selectedControls) {
                    float[] off = (float[]) sel.getTag(TAG_OFFSET);
                    if (off != null) {
                        float newX = e.getRawX() + off[0];
                        float newY = e.getRawY() + off[1];

                        // UX: Grid Snapping (20px) untuk memudahkan perataan antar tombol
                        newX = Math.round(newX / 20.0f) * 20.0f;
                        newY = Math.round(newY / 20.0f) * 20.0f;

                        // Clamping: Tetap menjaga dalam batas layar
                        newX = Math.max(0, Math.min(newX, gamepadArea.getWidth() - sel.getWidth()));
                        newY = Math.max(0, Math.min(newY, gamepadArea.getHeight() - sel.getHeight()));
                        sel.setX(newX); sel.setY(newY);
                    }
                }
            }
            return true;
        } else if (!isJoy) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                v.setPressed(true); v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                sendInput(id, "down");
            } else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                v.setPressed(false); sendInput(id, "up");
            }
            return true;
        }
        return false;
    }

    private void setupTouchpadLogic() {
        gamepadArea.setOnTouchListener((v, event) -> {
            if (!isMouseMode || isEditMode) return false;

            float x = event.getX();
            float y = event.getY();

            switch (event.getAction() & MotionEvent.ACTION_MASK) {
                case MotionEvent.ACTION_DOWN:
                    lastTouchX = x; lastTouchY = y;
                    touchDownTime = System.currentTimeMillis();
                    isDragging = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    float dx = (x - lastTouchX) * MOUSE_SENSITIVITY;
                    float dy = (y - lastTouchY) * MOUSE_SENSITIVITY;
                    if (Math.abs(dx) > 1 || Math.abs(dy) > 1) {
                        sendMouseMove((int)dx, (int)dy);
                        isDragging = true;
                    }
                    lastTouchX = x; lastTouchY = y;
                    break;
                case MotionEvent.ACTION_UP:
                    if (!isDragging && (System.currentTimeMillis() - touchDownTime) < TAP_TIMEOUT) {
                        if (event.getPointerCount() == 1) sendMouseClick("left", "click");
                    }
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    // Two finger tap for Right Click
                    if (event.getPointerCount() == 2) {
                        sendMouseClick("right", "click");
                        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    }
                    break;
            }
            return true;
        });
    }

    private void refreshControlVisuals() {
        for (View v : gameControls) {
            // Label ID (child kedua di kontainer RelativeLayout)
            TextView idLabel = null;
            if (v instanceof ViewGroup && ((ViewGroup) v).getChildCount() > 1) {
                View child = ((ViewGroup) v).getChildAt(1);
                if (child instanceof TextView) idLabel = (TextView) child;
            }

            boolean isSelected = selectedControls.contains(v);

            if (isEditMode) {
                v.setBackground(isSelected ? getEditorSelectedDrawable() : getEditorNormalDrawable());
                if (idLabel != null) {
                    idLabel.setVisibility(View.VISIBLE);
                    idLabel.setTextColor(isSelected ? Color.YELLOW : Color.parseColor("#AAFFFFFF"));
                }
            } else {
                if (idLabel != null) idLabel.setVisibility(View.GONE);
                if (v instanceof RelativeLayout && !(v instanceof JoystickView)) {
                    // Ini adalah kontainer tombol kita
                    String bid = (String) v.getTag(TAG_ID);
                    int baseColor = getButtonColorById(bid);
                    v.setBackground(getModernButtonDrawable(baseColor));
                } else {
                    v.setBackgroundColor(Color.TRANSPARENT);
                }
            }
        }
    }

    private GradientDrawable getEditorNormalDrawable() {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.argb(40, 255, 255, 255));
        gd.setStroke(2, Color.WHITE);
        gd.setCornerRadius(12);
        return gd;
    }

    private GradientDrawable getEditorSelectedDrawable() {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.argb(80, 255, 0, 51)); // ROG Red transparent
        gd.setStroke(4, Color.YELLOW);
        gd.setCornerRadius(12);
        return gd;
    }

    private StateListDrawable getModernButtonDrawable(int baseColor) {
        // ROG Style: Dark base with sharp red strokes
        int rogRed = Color.parseColor("#FF0033");
        int rogDark = Color.parseColor("#121212");

        // Normal State (Gradient)
        GradientDrawable normal = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] { Color.parseColor("#2A2A2A"), rogDark }
        );
        normal.setCornerRadius(12); // Sharp corners
        normal.setStroke(4, Color.parseColor("#33FFFFFF")); 

        // Pressed State (Lebih gelap)
        GradientDrawable pressed = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] { rogRed, Color.parseColor("#990000") }
        );
        pressed.setCornerRadius(12);
        pressed.setStroke(6, Color.WHITE);

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed}, pressed);
        states.addState(new int[] {}, normal);
        return states;
    }

    private int lightenColor(int color, float factor) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[2] = Math.min(1.0f, hsv[2] + factor);
        return Color.HSVToColor(hsv);
    }

    private int darkenColor(int color, float factor) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[2] = Math.max(0.0f, hsv[2] - factor);
        return Color.HSVToColor(hsv);
    }

    private int getButtonColorById(String id) {
        // ROG Theme focus on Red and Dark Grey
        if (id == null || id.isEmpty()) return Color.parseColor("#1A1A1A");
        // Ambil ID dasar (misal B12,B15 diambil B12-nya saja untuk warna)
        String bid = id.split(",")[0].toUpperCase().replace("B", "").trim();
        
        switch (bid) {
            case "0": return Color.parseColor("#FF0033"); // A - ROG Red
            case "1": return Color.parseColor("#E0E0E0"); // B - Silver
            case "2": return Color.parseColor("#FF0033"); // X - ROG Red
            case "3": return Color.parseColor("#E0E0E0"); // Y - Silver
            case "6":
            case "7": return Color.parseColor("#FF0033"); // Trigger Red
            case "12": case "13": 
            case "14": case "15": return Color.parseColor("#37474F"); // D-Pad - Blue Grey
            case "8": 
            case "9": 
            case "16": return Color.parseColor("#616161"); // Menu Buttons - Grey
            default: return Color.parseColor("#424242"); // Default Dark Grey
        }
    }

    private void createDefaultLayout() {
        // Gunakan gamepadArea untuk referensi dimensi agar lebih akurat
        int w = gamepadArea.getWidth(); if (w <= 0) w = 1920;
        int h = gamepadArea.getHeight(); if (h <= 0) h = 1080;
        for (View v : gameControls) gamepadArea.removeView(v);
        gameControls.clear();

        if (currentTheme.equals("MOBA")) createMobaLayout(w, h);
        else if (currentTheme.equals("FPS")) createFpsLayout(w, h);
        else createXboxLayout(w, h);

        saveProfile("Default");
        updateWallpaper();
    }

    private void createXboxLayout(int w, int h) {
        int bSize = (int) (h * 0.15f);
        int dSize = (int) (h * 0.13f);
        int joySize = (int) (h * 0.40f);

        // Left Side
        addNewAnalog("Left", w * 0.05f, h * 0.50f, joySize, 0.7f);
        
        // DPAD
        float dpadX = w * 0.25f;
        float dpadY = h * 0.65f;
        addNewButton("UP", "B12", dpadX, dpadY - dSize, dSize, 0.8f);
        addNewButton("DOWN", "B13", dpadX, dpadY + dSize, dSize, 0.8f);
        addNewButton("LEFT", "B14", dpadX - dSize, dpadY, dSize, 0.8f);
        addNewButton("RIGHT", "B15", dpadX + dSize, dpadY, dSize, 0.8f);
        
        // Shoulders
        addNewButton("LB", "B4", w * 0.05f, h * 0.10f, bSize, 0.8f);
        addNewButton("LT", "B6", w * 0.18f, h * 0.10f, bSize, 0.8f);
        
        // Center
        addNewButton("SEL", "B8", w * 0.38f, h * 0.10f, (int)(bSize*0.9), 0.8f);
        addNewButton("START", "B9", w * 0.52f, h * 0.10f, (int)(bSize*0.9), 0.8f);
        addNewButton("HOME", "B16", w * 0.47f, h * 0.25f, (int)(bSize*0.8), 0.6f);
        
        // ABXY
        float abxyX = w * 0.80f;
        float abxyY = h * 0.50f;
        addNewButton("Y", "B3", abxyX, abxyY - bSize, bSize, 0.8f);
        addNewButton("A", "B0", abxyX, abxyY + bSize, bSize, 0.8f);
        addNewButton("X", "B2", abxyX - bSize, abxyY, bSize, 0.8f);
        addNewButton("B", "B1", abxyX + bSize, abxyY, bSize, 0.8f);
        
        // Right Side
        addNewAnalog("Right", w * 0.62f, h * 0.60f, joySize, 0.7f);
        addNewButton("RB", "B5", w * 0.88f, h * 0.10f, bSize, 0.8f);
        addNewButton("RT", "B7", w * 0.75f, h * 0.10f, bSize, 0.8f);
    }

    private void createMobaLayout(int w, int h) {
        int joySize = (int) (h * 0.45f);
        int skillSize = (int) (h * 0.22f);
        int attackSize = (int) (h * 0.28f);

        // Movement
        addNewAnalog("Left", w * 0.05f, h * 0.50f, joySize, 0.8f);

        // Skills (Typical MOBA Pattern)
        addNewButton("S1", "B2", w * 0.72f, h * 0.55f, skillSize, 0.9f); // Skill 1
        addNewButton("S2", "B3", w * 0.78f, h * 0.35f, skillSize, 0.9f); // Skill 2
        addNewButton("S3", "B5", w * 0.88f, h * 0.25f, skillSize, 0.9f); // Ultimate
        
        // Main Attack
        addNewButton("ATK", "B0", w * 0.82f, h * 0.65f, attackSize, 1.0f);

        // Utilities
        addNewButton("REC", "B8", w * 0.40f, h * 0.80f, (int)(skillSize*0.8), 0.7f); // Recall
        addNewButton("REG", "B9", w * 0.50f, h * 0.80f, (int)(skillSize*0.8), 0.7f); // Regen
        addNewButton("SPL", "B1", w * 0.60f, h * 0.80f, (int)(skillSize*0.8), 0.7f); // Battle Spell
    }

    private void createFpsLayout(int w, int h) {
        int joySize = (int) (h * 0.35f);
        int bSize = (int) (h * 0.18f);
        int fireSize = (int) (h * 0.25f);

        // Movement
        addNewAnalog("Left", w * 0.05f, h * 0.55f, joySize, 0.8f);
        
        // Aim (Right side is usually empty for look-around, but we put a stick)
        addNewAnalog("Right", w * 0.60f, h * 0.55f, (int)(joySize*1.2), 0.4f);

        // Fire Buttons
        addNewButton("FIRE", "B7", w * 0.82f, h * 0.50f, fireSize, 0.9f);
        addNewButton("L-FIRE", "B6", w * 0.05f, h * 0.20f, (int)(fireSize*0.8), 0.6f);

        // Actions
        addNewButton("JUMP", "B0", w * 0.90f, h * 0.45f, bSize, 0.8f);
        addNewButton("CROUCH", "B1", w * 0.90f, h * 0.65f, bSize, 0.8f);
        addNewButton("PRONE", "B2", w * 0.82f, h * 0.80f, bSize, 0.8f);
        addNewButton("SCOPE", "B3", w * 0.72f, h * 0.35f, bSize, 0.8f);
        addNewButton("RELOAD", "B4", w * 0.70f, h * 0.80f, bSize, 0.8f);

        // Menu
        addNewButton("BAG", "B8", w * 0.02f, h * 0.80f, bSize, 0.7f);
        addNewButton("MAP", "B9", w * 0.85f, h * 0.02f, bSize, 0.7f);
    }

    private void sendInput(String buttonId, String action) {
        if (webSocket != null && isConnected && buttonId != null) {
            try {
                // Pecah ID jika mengandung koma (untuk tombol diagonal/kombinasi)
                String[] ids = buttonId.split(",");
                for (String id : ids) {
                    JSONObject json = new JSONObject();
                    json.put("t", "i"); // t: type (input)
                    json.put("id", id.trim());
                    json.put("a", action.toLowerCase().equals("down") ? "down" : "up");
                    webSocket.send(json.toString());
                }
            } catch (Exception ignored) {}
        }
    }

    private void sendJoystickInput(String stick, float x, float y) {
        if (webSocket != null && isConnected && stick != null) {
            try {
                JSONObject json = new JSONObject();
                json.put("t", "a"); // t: type (axis)
                json.put("ax", stick.equals("Left") ? "LX" : "RX");
                json.put("v", x);
                webSocket.send(json.toString());

                JSONObject jsonY = new JSONObject();
                jsonY.put("t", "a");
                jsonY.put("ax", stick.equals("Left") ? "LY" : "RY");
                // Inversi sumbu Y karena Android Y-down sedangkan Gamepad Y-up
                jsonY.put("v", -y);
                webSocket.send(jsonY.toString());
            } catch (Exception ignored) {}
        }
    }

    private void showKeyboardDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Remote Keyboard");
        
        final EditText input = new EditText(this);
        input.setHint("Type text to send to PC...");
        builder.setView(input);

        builder.setPositiveButton("Send", (dialog, which) -> {
            String text = input.getText().toString();
            if (!text.isEmpty()) sendKeyboardText(text);
        });
        builder.setNegativeButton("Cancel", (dialog, which) -> dialog.cancel());

        AlertDialog dialog = builder.create();
        dialog.show();
        
        // Auto show soft keyboard
        input.requestFocus();
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }

    private void sendMouseMove(int dx, int dy) {
        if (!isConnected) return;
        executor.execute(() -> {
            try {
                JSONObject json = new JSONObject();
                json.put("deltaX", dx);
                json.put("deltaY", dy);
                sendPostRequest("/api/mouse/move", json);
            } catch (Exception ignored) {}
        });
    }

    private void sendMouseClick(String button, String action) {
        if (!isConnected) return;
        executor.execute(() -> {
            try {
                JSONObject json = new JSONObject();
                json.put("button", button);
                json.put("action", action);
                sendPostRequest("/api/mouse/click", json);
            } catch (Exception ignored) {}
        });
    }

    private void sendMouseScroll(int delta) {
        if (!isConnected) return;
        executor.execute(() -> {
            try {
                JSONObject json = new JSONObject();
                json.put("delta", delta);
                sendPostRequest("/api/mouse/scroll", json);
            } catch (Exception ignored) {}
        });
    }

    private void sendKeyboardText(String text) {
        if (!isConnected) return;
        executor.execute(() -> {
            try {
                JSONObject json = new JSONObject();
                json.put("text", text);
                sendPostRequest("/api/keyboard/text", json);
            } catch (Exception ignored) {}
        });
    }

    // Helper untuk mengurangi duplikasi kode request
    private void sendPostRequest(String endpoint, JSONObject json) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(serverUrl + endpoint).openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("X-Gamepad-Token", prefs.getString("security_token", "DefaultSecretToken"));
        conn.setConnectTimeout(500);
        conn.setDoOutput(true);
        conn.getOutputStream().write(json.toString().getBytes("UTF-8"));
        
        try {
            int code = conn.getResponseCode();
            if (code >= 200 && code < 300) {
                conn.getInputStream().close();
            } else if (conn.getErrorStream() != null) {
                conn.getErrorStream().close();
            }
        } finally {
            conn.disconnect();
        }
    }

    private void showProfileManager() {
        Set<String> profiles = prefs.getStringSet("profile_list_" + currentTheme, new HashSet<>(Collections.singletonList("Default")));
        List<String> profileList = new ArrayList<>(profiles);
        Collections.sort(profileList);

        String[] items = profileList.toArray(new String[0]);
        new AlertDialog.Builder(this)
                .setTitle(currentTheme + " Profiles")
                .setItems(items, (d, w) -> {
                    currentProfile = items[w];
                    loadProfile(currentProfile);
                })
                .setPositiveButton("Create New", (d, w) -> promptNewProfile())
                .setNegativeButton("Close", null)
                .show();
    }

    private void promptNewProfile() {
        EditText input = new EditText(this);
        input.setHint("Profile Name");
        new AlertDialog.Builder(this)
                .setTitle("New Profile")
                .setView(input)
                .setPositiveButton("Save Current Layout", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (!name.isEmpty()) {
                        currentProfile = name;
                        saveProfile(name);
                        Set<String> profiles = new HashSet<>(prefs.getStringSet("profile_list_" + currentTheme, new HashSet<>()));
                        profiles.add(name);
                        prefs.edit().putStringSet("profile_list_" + currentTheme, profiles).apply();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void saveProfile(String name) {
        try {
            JSONObject root = new JSONObject();
            root.put("version", 1);
            root.put("theme", currentTheme);
            root.put("profileName", name);

            JSONArray array = new JSONArray();
            for (View v : gameControls) {
                JSONObject o = new JSONObject();
                boolean isAnalog = v instanceof JoystickView;
                o.put("isAnalog", isAnalog);

                String label = "";
                if (!isAnalog && v instanceof ViewGroup) {
                    View child = ((ViewGroup) v).getChildAt(0);
                    if (child instanceof Button) label = ((Button) child).getText().toString();
                }
                o.put("label", label);
                o.put("id", v.getTag(TAG_ID));
                o.put("x", (double) v.getX());
                o.put("y", (double) v.getY());
                o.put("size", v.getLayoutParams().width);
                o.put("alpha", (double) v.getAlpha());
                array.put(o);
            }
            root.put("controls", array);

            prefs.edit().putString("profile_" + currentTheme + "_" + name, root.toString()).apply();
            Toast.makeText(this, "Layout '" + name + "' Saved", Toast.LENGTH_SHORT).show();
        } catch (Exception ignored) {}
    }

    private void loadProfile(String name) {
        try {
            String data = prefs.getString("profile_" + currentTheme + "_" + name, null);
            if (data == null) {
                createDefaultLayout();
                return;
            }
            for (View v : gameControls) gamepadArea.removeView(v);
            gameControls.clear();

            JSONArray array;
            if (data.startsWith("{")) {
                JSONObject root = new JSONObject(data);
                array = root.getJSONArray("controls");
            } else {
                array = new JSONArray(data); // Support legacy format
            }

            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.getJSONObject(i);
                if (o.getBoolean("isAnalog")) {
                    addNewAnalog(o.optString("id", "Analog"), (float) o.getDouble("x"), (float) o.getDouble("y"), o.optInt("size", 450), (float) o.optDouble("alpha", 0.8));
                } else {
                    addNewButton(o.optString("label", "BTN"), o.optString("id", "B0"), (float) o.getDouble("x"), (float) o.getDouble("y"), o.optInt("size", 180), (float) o.optDouble("alpha", 0.8));
                }
            }
            Toast.makeText(this, "Layout '" + name + "' Loaded", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            createDefaultLayout();
        }
    }

    private void updateWallpaper() {
        String uriString = prefs.getString("wallpaper_" + currentTheme, null);
        if (uriString != null) {
            try {
                wallpaperView.setImageURI(Uri.parse(uriString));
                wallpaperView.setVisibility(View.VISIBLE);
            } catch (Exception e) {
                wallpaperView.setVisibility(View.GONE);
            }
        } else {
            wallpaperView.setVisibility(View.GONE);
        }
    }

    private void exportProfileToClipboard() {
        String data = prefs.getString("profile_" + currentTheme + "_" + currentProfile, "");
        if (!data.isEmpty()) {
            try {
                JSONObject json = new JSONObject(data);
                String prettyJson = json.toString(4); // Indent 4 spaces
                ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                ClipData clip = ClipData.newPlainText("ROG Gamepad Layout", prettyJson);
                clipboard.setPrimaryClip(clip);
                Toast.makeText(this, "Layout code copied!", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "Export failed", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void importProfileFromClipboard() {
        EditText input = new EditText(this);
        input.setHint("Paste layout code here...");
        new AlertDialog.Builder(this).setTitle("Import Layout").setView(input)
            .setPositiveButton("Import", (d, w) -> {
                String jsonStr = input.getText().toString().trim();
                try {
                    JSONObject root = new JSONObject(jsonStr);
                    prefs.edit().putString("profile_" + currentTheme + "_Imported", jsonStr).apply();
                    currentProfile = "Imported";
                    loadProfile("Imported");
                    Toast.makeText(this, "Import successful!", Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    try {
                        new JSONArray(jsonStr); // Try legacy format
                        prefs.edit().putString("profile_" + currentTheme + "_Imported", jsonStr).apply();
                        currentProfile = "Imported";
                        loadProfile("Imported");
                        Toast.makeText(this, "Legacy layout imported!", Toast.LENGTH_SHORT).show();
                    } catch (Exception e2) {
                        Toast.makeText(this, "Invalid layout code format!", Toast.LENGTH_SHORT).show();
                    }
                }
            }).show();
    }

    private boolean checkHealth(String u) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(u + "/api/health").openConnection();
            c.setConnectTimeout(500);
            return c.getResponseCode() == 200;
        } catch (Exception e) { return false; }
    }

    private void promptServerIp() {
        EditText input = new EditText(this);
        input.setText(serverUrl.replace("http://", ""));
        new AlertDialog.Builder(this).setTitle("PC IP Address").setView(input)
            .setPositiveButton("Connect", (d, w) -> {
                serverUrl = "http://" + input.getText().toString();
                prefs.edit().putString("server_url", serverUrl).apply();
                testConnection();
            }).show();
    }

    private void promptSecurityToken() {
        EditText input = new EditText(this);
        input.setText(prefs.getString("security_token", "DefaultSecretToken"));
        new AlertDialog.Builder(this).setTitle("Security Token").setView(input)
            .setMessage("Masukkan token yang sama dengan yang ada di PC Server.")
            .setPositiveButton("Save", (d, w) -> {
                String token = input.getText().toString().trim();
                if (!token.isEmpty()) {
                    prefs.edit().putString("security_token", token).apply();
                    initWebSocket(); // Re-koneksi otomatis dengan token baru
                    Toast.makeText(this, "Token updated. Reconnecting...", Toast.LENGTH_SHORT).show();
                }
            }).setNegativeButton("Cancel", null).show();
    }
}
