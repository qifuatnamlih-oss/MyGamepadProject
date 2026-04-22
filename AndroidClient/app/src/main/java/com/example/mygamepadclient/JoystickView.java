package com.example.mygamepadclient;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

public class JoystickView extends View {
    private Paint basePaint;
    private Paint handlePaint;
    private Paint strokePaint;
    private boolean isPressed = false;
    private boolean wasInDeadzone = true;
    
    private float centerX;
    private float centerY;
    private float baseRadius;
    private float handleRadius;
    private float deadzone = 0.15f; // 15% area mati di tengah
    
    private float handleX;
    private float handleY;

    private OnJoystickMoveListener listener;

    public interface OnJoystickMoveListener {
        void onValueChanged(float xPercent, float yPercent, int id);
    }

    public JoystickView(Context context) {
        super(context);
        init();
    }

    public JoystickView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        basePaint.setStyle(Paint.Style.FILL);
        // ROG Dark Surface
        basePaint.setColor(Color.parseColor("#CC0A0A0A"));

        strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(6);
        strokePaint.setColor(Color.parseColor("#FF0033")); // Neon Red Stroke

        handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        handlePaint.setStyle(Paint.Style.FILL);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        centerX = w / 2f;
        centerY = h / 2f;
        baseRadius = Math.min(w, h) / 3.5f;
        handleRadius = baseRadius / 1.8f;
        handleX = centerX;
        handleY = centerY;
        updateHandlePaint();
    }

    private void updateHandlePaint() {
        int centerColor = isPressed ? Color.parseColor("#FF3366") : Color.parseColor("#FF0033");
        int edgeColor = isPressed ? Color.parseColor("#990000") : Color.parseColor("#440000");
        
        // Gradient untuk efek 3D pada handle
        handlePaint.setShader(new RadialGradient(
                centerX, centerY, handleRadius,
                new int[]{centerColor, edgeColor},
                null, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        // Gambar area luar (base) dengan efek glow
        basePaint.setShadowLayer(20, 0, 0, Color.parseColor("#66FF0033"));
        canvas.drawCircle(centerX, centerY, baseRadius, basePaint);
        basePaint.clearShadowLayer();
        
        canvas.drawCircle(centerX, centerY, baseRadius, strokePaint);

        // Gambar area tengah (deadzone indicator)
        strokePaint.setAlpha(60); // Transparan agar tidak mengganggu
        canvas.drawCircle(centerX, centerY, baseRadius * deadzone, strokePaint);
        strokePaint.setAlpha(255);

        // Gambar handle (stick)
        canvas.save();
        canvas.translate(handleX - centerX, handleY - centerY);
        canvas.drawCircle(centerX, centerY, handleRadius, handlePaint);
        canvas.restore();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return false;

        float touchX = event.getX();
        float touchY = event.getY();

        // Hitung jarak dari pusat
        float absX = touchX - centerX;
        float absY = touchY - centerY;
        float distance = (float) Math.sqrt(Math.pow(absX, 2) + Math.pow(absY, 2));

        if (event.getAction() == MotionEvent.ACTION_DOWN) performClick();

        if (event.getAction() == MotionEvent.ACTION_DOWN || event.getAction() == MotionEvent.ACTION_MOVE) {
            isPressed = true;
            if (distance <= baseRadius) {
                handleX = touchX;
                handleY = touchY;
            } else {
                // Clamp posisi handle agar tetap di dalam lingkaran base
                float ratio = baseRadius / distance;
                handleX = centerX + absX * ratio;
                handleY = centerY + absY * ratio;
            }
        } else {
            // Snap kembali ke tengah saat dilepas
            isPressed = false;
            handleX = centerX;
            handleY = centerY;
        }

        updateHandlePaint();
        invalidate(); // Redraw

        if (listener != null) {
            // Normalisasi nilai ke rentang -1.0 sampai 1.0
            float xPercent = (handleX - centerX) / baseRadius;
            float yPercent = (handleY - centerY) / baseRadius;
            
            float magnitude = (float) Math.sqrt(xPercent * xPercent + yPercent * yPercent);

            // UX: Haptic feedback saat melewati batas deadzone
            boolean isInDeadzone = magnitude < deadzone;
            if (isInDeadzone != wasInDeadzone) {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                wasInDeadzone = isInDeadzone;
            }

            if (magnitude < deadzone || magnitude == 0) {
                xPercent = 0;
                yPercent = 0;
            } else {
                // Normalisasi linear agar input halus mulai dari 0 tepat setelah melewati deadzone
                float normalizedMagnitude = (magnitude - deadzone) / (1.0f - deadzone);
                xPercent = (xPercent / magnitude) * normalizedMagnitude;
                yPercent = (yPercent / magnitude) * normalizedMagnitude;
            }

            // Y dibalik karena koordinat layar Android (0,0 di kiri atas)
            // dikali -1 agar UP bernilai positif seperti standar gamepad
            listener.onValueChanged(xPercent, -yPercent, getId());
        }

        return true;
    }

    public void setJoystickListener(OnJoystickMoveListener listener) {
        this.listener = listener;
    }

    /**
     * Set nilai deadzone (0.0 sampai 1.0)
     */
    public void setDeadzone(float deadzone) {
        this.deadzone = Math.max(0, Math.min(deadzone, 1.0f));
        invalidate();
    }
}