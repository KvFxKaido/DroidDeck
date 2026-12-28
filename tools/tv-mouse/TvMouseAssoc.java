import java.lang.reflect.Method;

/**
 * Pins input devices to a display's physical port, so Android puts a mouse pointer on a docked TV.
 * Run as the adb shell user, which holds ASSOCIATE_INPUT_DEVICE_TO_DISPLAY:
 *   CLASSPATH=<this dex> app_process / TvMouseAssoc add <displayId> <inputPort>...
 *   CLASSPATH=<this dex> app_process / TvMouseAssoc remove <inputPort>...
 *   CLASSPATH=<this dex> app_process / TvMouseAssoc pin <displayId> <descriptor>...
 *   CLASSPATH=<this dex> app_process / TvMouseAssoc move <displayId> <descriptor>...
 * pin and move (Android 16) are for devices without an input port, such as Bluetooth controllers. A connected device
 * keeps its display after the association is removed, so move points it at another display first.
 * Associations live in memory and end at a reboot. Built into app/src/main/res/raw/tv_mouse_assoc.bin
 * by tools/tv-mouse/build.sh.
 */
public final class TvMouseAssoc {
    private static final long APPLY_MS = 500;

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("usage: add <displayId> <inputPort>... | remove <inputPort>... | pin|move <displayId> <descriptor>...");
            System.exit(2);
        }
        Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "input");
        Object input = Class.forName("android.hardware.input.IInputManager$Stub")
            .getMethod("asInterface", Class.forName("android.os.IBinder")).invoke(null, binder);
        if (args[0].equals("add")) {
            int port = port(Integer.parseInt(args[1]));
            Method add = input.getClass().getMethod("addPortAssociation", String.class, int.class);
            for (int i = 2; i < args.length; i++) add.invoke(input, args[i], port);
            System.out.println("port=" + port + " added=" + (args.length - 2));
        } else if (args[0].equals("remove")) {
            Method remove = input.getClass().getMethod("removePortAssociation", String.class);
            for (int i = 1; i < args.length; i++) remove.invoke(input, args[i]);
            System.out.println("removed=" + (args.length - 1));
        } else if (args[0].equals("pin") || args[0].equals("move")) {
            String display = (String) field(Integer.parseInt(args[1]), "uniqueId");
            Method add = input.getClass().getMethod("addUniqueIdAssociationByDescriptor", String.class, String.class);
            for (int i = 2; i < args.length; i++) add.invoke(input, args[i], display);
            if (args[0].equals("move")) {
                // Android applies the change on another thread and would miss one removed at once.
                Thread.sleep(APPLY_MS);
                Method remove = input.getClass().getMethod("removeUniqueIdAssociationByDescriptor", String.class);
                for (int i = 2; i < args.length; i++) remove.invoke(input, args[i]);
            }
            System.out.println(args[0] + " " + display + " devices=" + (args.length - 2));
        } else {
            System.err.println("unknown command " + args[0]);
            System.exit(2);
        }
    }

    /** The physical port of a logical display, which stays the same when the display reconnects under a new id. */
    private static int port(int displayId) throws Exception {
        Object address = field(displayId, "address");
        if (address == null) throw new IllegalStateException("display " + displayId + " has no address");
        return ((Number) address.getClass().getMethod("getPort").invoke(address)).intValue();
    }

    private static Object field(int displayId, String name) throws Exception {
        Object global = Class.forName("android.hardware.display.DisplayManagerGlobal").getMethod("getInstance").invoke(null);
        Object info = global.getClass().getMethod("getDisplayInfo", int.class).invoke(global, displayId);
        if (info == null) throw new IllegalStateException("no display " + displayId);
        return info.getClass().getField(name).get(info);
    }
}
