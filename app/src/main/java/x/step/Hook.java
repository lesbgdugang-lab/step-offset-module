package x.step;
import android.hardware.Sensor;
import de.robv.android.xposed.*;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.util.Map;

public class Hook implements IXposedHookLoadPackage {
  public void handleLoadPackage(XC_LoadPackage.LoadPackageParam p) {
    XposedHelpers.findAndHookMethod("android.hardware.SystemSensorManager$SensorEventQueue",
      p.classLoader, "dispatchSensorEvent", int.class, float[].class, int.class, long.class,
      new XC_MethodHook() {
        protected void beforeHookedMethod(MethodHookParam m) {
          Object mgr = XposedHelpers.getObjectField(m.thisObject, "mManager");
          Map<?, ?> map = (Map<?, ?>) XposedHelpers.getObjectField(mgr, "mHandleToSensor");
          Sensor s = (Sensor) map.get(m.args[0]);
          if (s == null || s.getType() != Sensor.TYPE_STEP_COUNTER) return;
          String v = (String) XposedHelpers.callStaticMethod(
            XposedHelpers.findClass("android.os.SystemProperties", null), "get", "debug.stepoffset", "0");
          try { ((float[]) m.args[1])[0] += Integer.parseInt(v); } catch (NumberFormatException e) {}
        }
      });
  }
}
