package x.step;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import de.robv.android.xposed.*;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.lang.reflect.Constructor;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;

public class Hook implements IXposedHookLoadPackage {
  private final List<Object[]> listeners = new CopyOnWriteArrayList<>();
  private final Random random = new Random();
  private float lastReal = -1;
  private int fake = 0;
  private boolean running = false;

  public void handleLoadPackage(XC_LoadPackage.LoadPackageParam p) {
    Class<?> manager = XposedHelpers.findClass("android.hardware.SystemSensorManager", p.classLoader);

    XposedBridge.hookAllMethods(manager, "registerListenerImpl", new XC_MethodHook() {
      protected void afterHookedMethod(MethodHookParam m) {
        Sensor s = (Sensor) m.args[1];
        if (s == null || (s.getType() != Sensor.TYPE_STEP_COUNTER
            && s.getType() != Sensor.TYPE_STEP_DETECTOR)) return;
        Handler h = m.args[3] != null ? (Handler) m.args[3] : new Handler(Looper.getMainLooper());
        listeners.add(new Object[] { m.args[0], s, h });
        XposedBridge.log("StepFake: listener on sensor type " + s.getType());
        start();
      }
    });

    XposedBridge.hookAllMethods(manager, "unregisterListenerImpl", new XC_MethodHook() {
      protected void beforeHookedMethod(MethodHookParam m) {
        for (Object[] l : listeners) {
          if (l[0] == m.args[0] && (m.args[1] == null || l[1] == m.args[1])) listeners.remove(l);
        }
      }
    });

    // keep real counter events consistent with the fake ones
    XposedHelpers.findAndHookMethod("android.hardware.SystemSensorManager$SensorEventQueue",
      p.classLoader, "dispatchSensorEvent", int.class, float[].class, int.class, long.class,
      new XC_MethodHook() {
        protected void beforeHookedMethod(MethodHookParam m) {
          for (Object[] l : listeners) {
            Sensor s = (Sensor) l[1];
            if (s.getType() == Sensor.TYPE_STEP_COUNTER
                && (int) XposedHelpers.callMethod(s, "getHandle") == (int) m.args[0]) {
              float[] values = (float[]) m.args[1];
              lastReal = values[0];
              values[0] += fake;
              return;
            }
          }
        }
      });
  }

  private synchronized void start() {
    if (running) return;
    running = true;
    final Handler timer = new Handler(Looper.getMainLooper());
    timer.post(new Runnable() {
      public void run() {
        if (fake < target()) {
          fake++;
          for (final Object[] l : listeners) send(l);
        }
        timer.postDelayed(this, 500 + random.nextInt(200));
      }
    });
  }

  private int target() {
    try {
      return Integer.parseInt((String) XposedHelpers.callStaticMethod(
        XposedHelpers.findClass("android.os.SystemProperties", null), "get", "debug.stepfake", "0"));
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  private void send(final Object[] l) {
    final Sensor s = (Sensor) l[1];
    final boolean counter = s.getType() == Sensor.TYPE_STEP_COUNTER;
    if (counter && lastReal < 0) return; // needs one real value first
    ((Handler) l[2]).post(new Runnable() {
      public void run() {
        try {
          Constructor<SensorEvent> c = SensorEvent.class.getDeclaredConstructor(int.class);
          c.setAccessible(true);
          SensorEvent e = c.newInstance(1);
          e.values[0] = counter ? lastReal + fake : 1f;
          e.sensor = s;
          e.accuracy = 3;
          e.timestamp = SystemClock.elapsedRealtimeNanos();
          ((SensorEventListener) l[0]).onSensorChanged(e);
        } catch (Exception ex) {
          XposedBridge.log(ex);
        }
      }
    });
  }
}
