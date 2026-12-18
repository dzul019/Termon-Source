package com.ilmi.termon.perception;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import com.ilmi.termon.Logger;
import org.json.JSONObject;

public class SensorFusion {

    private static SensorFusion instance;
    private SensorManager sensorManager;
    private Sensor accelerometer;
    private Sensor gyroscope;
    private Sensor magnetometer;
    private Sensor lightSensor;
    private Sensor proximitySensor;
    private Sensor barometer;

    private final Object sensorLock = new Object();
    private final float[] accelValues = new float[3];
    private final float[] gyroValues = new float[3];
    private final float[] magValues = new float[3];
    private volatile float lightValue = -1;
    private volatile float proximityValue = -1;
    private volatile float pressureValue = -1;

    private volatile boolean hasAccel = false;
    private volatile boolean hasGyro = false;
    private volatile boolean hasMag = false;
    private volatile boolean hasLight = false;
    private volatile boolean hasProximity = false;
    private volatile boolean hasBarometer = false;

    private volatile boolean isListening = false;

    private SensorEventListener accelListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            if (event == null || event.values == null || event.values.length < 3) return;
            synchronized (sensorLock) {
                System.arraycopy(event.values, 0, accelValues, 0, 3);
            }
            hasAccel = true;
        }
        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    };

    private SensorEventListener gyroListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            if (event == null || event.values == null || event.values.length < 3) return;
            synchronized (sensorLock) {
                System.arraycopy(event.values, 0, gyroValues, 0, 3);
            }
            hasGyro = true;
        }
        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    };

    private SensorEventListener magListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            if (event == null || event.values == null || event.values.length < 3) return;
            synchronized (sensorLock) {
                System.arraycopy(event.values, 0, magValues, 0, 3);
            }
            hasMag = true;
        }
        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    };

    private SensorEventListener lightListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            if (event == null || event.values == null || event.values.length < 1) return;
            lightValue = event.values[0];
            hasLight = true;
        }
        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    };

    private SensorEventListener proximityListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            if (event == null || event.values == null || event.values.length < 1) return;
            proximityValue = event.values[0];
            hasProximity = true;
        }
        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    };

    private SensorEventListener baroListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            if (event == null || event.values == null || event.values.length < 1) return;
            pressureValue = event.values[0];
            hasBarometer = true;
        }
        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    };

    public static SensorFusion getInstance() {
        if (instance == null) {
            instance = new SensorFusion();
        }
        return instance;
    }

    public void init(Context context) {
        sensorManager = (SensorManager) context.getApplicationContext().getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager == null) return;

        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        magnetometer = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
        lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT);
        proximitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY);
        barometer = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE);
    }

    public void startListening() {
        if (isListening || sensorManager == null) return;

        if (accelerometer != null) sensorManager.registerListener(accelListener, accelerometer, SensorManager.SENSOR_DELAY_NORMAL);
        if (gyroscope != null) sensorManager.registerListener(gyroListener, gyroscope, SensorManager.SENSOR_DELAY_NORMAL);
        if (magnetometer != null) sensorManager.registerListener(magListener, magnetometer, SensorManager.SENSOR_DELAY_NORMAL);
        if (lightSensor != null) sensorManager.registerListener(lightListener, lightSensor, SensorManager.SENSOR_DELAY_NORMAL);
        if (proximitySensor != null) sensorManager.registerListener(proximityListener, proximitySensor, SensorManager.SENSOR_DELAY_NORMAL);
        if (barometer != null) sensorManager.registerListener(baroListener, barometer, SensorManager.SENSOR_DELAY_NORMAL);

        isListening = true;
        Logger.add("[SensorFusion] Started listening");
    }

    public void stopListening() {
        if (!isListening || sensorManager == null) return;

        sensorManager.unregisterListener(accelListener);
        sensorManager.unregisterListener(gyroListener);
        sensorManager.unregisterListener(magListener);
        sensorManager.unregisterListener(lightListener);
        sensorManager.unregisterListener(proximityListener);
        sensorManager.unregisterListener(baroListener);

        isListening = false;
        Logger.add("[SensorFusion] Stopped listening");
    }

    public String getSensorState() {
        StringBuilder sb = new StringBuilder();
        sb.append("=== SENSOR STATE ===\n\n");

        if (hasAccel) {
            float ax, ay, az;
            synchronized (sensorLock) {
                ax = accelValues[0];
                ay = accelValues[1];
                az = accelValues[2];
            }
            float mag = (float) Math.sqrt(ax * ax + ay * ay + az * az);
            sb.append("Accelerometer:\n");
            sb.append("  X: ").append(String.format("%.2f", ax)).append(" m/s²\n");
            sb.append("  Y: ").append(String.format("%.2f", ay)).append(" m/s²\n");
            sb.append("  Z: ").append(String.format("%.2f", az)).append(" m/s²\n");
            sb.append("  Magnitude: ").append(String.format("%.2f", mag)).append(" m/s²\n\n");
        }

        if (hasGyro) {
            float gx, gy, gz;
            synchronized (sensorLock) {
                gx = gyroValues[0];
                gy = gyroValues[1];
                gz = gyroValues[2];
            }
            sb.append("Gyroscope:\n");
            sb.append("  X: ").append(String.format("%.2f", gx)).append(" rad/s\n");
            sb.append("  Y: ").append(String.format("%.2f", gy)).append(" rad/s\n");
            sb.append("  Z: ").append(String.format("%.2f", gz)).append(" rad/s\n\n");
        }

        if (hasMag) {
            float mx, my, mz;
            synchronized (sensorLock) {
                mx = magValues[0];
                my = magValues[1];
                mz = magValues[2];
            }
            sb.append("Magnetometer:\n");
            sb.append("  X: ").append(String.format("%.2f", mx)).append(" μT\n");
            sb.append("  Y: ").append(String.format("%.2f", my)).append(" μT\n");
            sb.append("  Z: ").append(String.format("%.2f", mz)).append(" μT\n\n");
        }

        if (hasLight) {
            sb.append("Light: ").append(String.format("%.1f", lightValue)).append(" lux\n\n");
        }

        if (hasProximity) {
            sb.append("Proximity: ").append(proximityValue).append(" cm\n\n");
        }

        if (hasBarometer) {
            sb.append("Pressure: ").append(String.format("%.1f", pressureValue)).append(" hPa\n\n");
        }

        return sb.toString();
    }

    public float getAccelMagnitude() {
        float x, y, z;
        synchronized (sensorLock) {
            x = accelValues[0];
            y = accelValues[1];
            z = accelValues[2];
        }
        return (float) Math.sqrt(x * x + y * y + z * z);
    }

    public boolean isDeviceMoving() {
        if (!hasAccel) return false;
        float magnitude = getAccelMagnitude();
        return Math.abs(magnitude - 9.81f) > 1.5f;
    }

    public boolean isDeviceShaking() {
        if (!hasAccel) return false;
        float magnitude = getAccelMagnitude();
        return Math.abs(magnitude - 9.81f) > 3.0f;
    }

    public boolean isFaceNear() {
        if (!hasProximity) return false;
        return proximityValue >= 0 && proximityValue < 5;
    }

    public boolean isDarkEnvironment() {
        if (!hasLight) return false;
        return lightValue < 10;
    }

    public float getTiltAngle() {
        if (!hasAccel) return 0;
        float x, y, z;
        synchronized (sensorLock) {
            x = accelValues[0];
            y = accelValues[1];
            z = accelValues[2];
        }
        return (float) Math.toDegrees(Math.atan2(x, Math.sqrt(y * y + z * z)));
    }

    public String getOrientation() {
        float tilt = getTiltAngle();
        if (tilt > 60) return "Portrait Upside Down";
        if (tilt > 30) return "Portrait Tilted Right";
        if (tilt > -30) return "Flat";
        if (tilt > -60) return "Portrait Tilted Left";
        return "Landscape";
    }

    public String toJson() {
        try {
            float ax, ay, az;
            synchronized (sensorLock) {
                ax = accelValues[0];
                ay = accelValues[1];
                az = accelValues[2];
            }
            JSONObject obj = new JSONObject();
            obj.put("accelX", ax);
            obj.put("accelY", ay);
            obj.put("accelZ", az);
            obj.put("moving", isDeviceMoving());
            obj.put("shaking", isDeviceShaking());
            obj.put("faceNear", isFaceNear());
            obj.put("dark", isDarkEnvironment());
            obj.put("light", lightValue);
            obj.put("orientation", getOrientation());
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }
}
