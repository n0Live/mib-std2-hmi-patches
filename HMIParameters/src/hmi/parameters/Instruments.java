package hmi.parameters;

import hmi.battery.BuiltinInstrument;
import hmi.patches.log.PatchLogger;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URL;
import java.util.Enumeration;
import java.util.Hashtable;
import java.util.Vector;

final class Instruments {
    private static final String SERVICES = "META-INF/services/hmi.parameters.InstrumentProvider";
    private static InstrumentProvider[] providers;

    private Instruments() { }

    static Instrument[] forScreen(String screen) {
        Instrument[] instruments = BuiltinInstrument.forScreen(InstrumentProvider.SPORT.equals(screen));
        InstrumentProvider[] available = providers();
        for (int i = 0; i < available.length; i++) {
            InstrumentProvider provider = available[i];
            try {
                instruments = merge(instruments, provider.instrumentsFor(screen));
            } catch (RuntimeException e) {
                providerFailed(provider, screen, e);
            } catch (LinkageError e) {
                providerFailed(provider, screen, e);
            }
        }
        return instruments;
    }

    private static void providerFailed(InstrumentProvider provider, String screen, Throwable error) {
        PatchLogger.PARAMETERS.warn("INSTRUMENT PROVIDER_FAILED " + provider.getClass().getName()
            + " screen=" + screen + " " + error);
    }

    private static Instrument[] merge(Instrument[] current, Instrument[] extra) {
        if (extra == null || extra.length == 0) return current;
        Hashtable names = new Hashtable();
        Vector result = new Vector();
        for (int i = 0; i < current.length; i++) {
            names.put(current[i].id(), Boolean.TRUE);
            result.addElement(current[i]);
        }
        for (int i = 0; i < extra.length; i++) {
            Instrument item = extra[i];
            if (item == null) continue;
            String id = item.id();
            if (id == null || !id.startsWith("ListItem_") || names.containsKey(id)) continue;
            names.put(id, Boolean.TRUE);
            result.addElement(item);
        }
        Instrument[] instruments = new Instrument[result.size()];
        result.copyInto(instruments);
        return instruments;
    }

    private static synchronized InstrumentProvider[] providers() {
        if (providers != null) return providers;
        Vector found = new Vector();
        Hashtable seen = new Hashtable();
        try {
            ClassLoader loader = ClassLoader.getSystemClassLoader();
            Enumeration descriptors = ClassLoader.getSystemResources(SERVICES);
            while (descriptors.hasMoreElements())
                readProviders((URL) descriptors.nextElement(), loader, seen, found);
        } catch (Exception e) {
            PatchLogger.PARAMETERS.warn("INSTRUMENT PROVIDER_DISCOVERY_FAILED " + e);
        }
        providers = new InstrumentProvider[found.size()];
        found.copyInto(providers);
        return providers;
    }

    private static void readProviders(URL descriptor, ClassLoader loader, Hashtable seen, Vector found) {
        try {
            BufferedReader reader = new BufferedReader(new InputStreamReader(descriptor.openStream(), "UTF-8"));
            try {
                String line;
                while ((line = reader.readLine()) != null) {
                    int comment = line.indexOf('#');
                    String name = (comment < 0 ? line : line.substring(0, comment)).trim();
                    if (name.length() == 0 || seen.put(name, Boolean.TRUE) != null) continue;
                    addProvider(name, loader, found);
                }
            } finally {
                reader.close();
            }
        } catch (Exception e) {
            PatchLogger.PARAMETERS.warn("INSTRUMENT PROVIDER_DESCRIPTOR_FAILED " + descriptor + " " + e);
        }
    }

    private static void addProvider(String name, ClassLoader loader, Vector found) {
        try {
            Class type = Class.forName(name, false, loader);
            if (!InstrumentProvider.class.isAssignableFrom(type))
                throw new IllegalArgumentException("not an InstrumentProvider");
            found.addElement(type.newInstance());
        } catch (Exception e) {
            PatchLogger.PARAMETERS.warn("INSTRUMENT PROVIDER_UNAVAILABLE " + name + " " + e);
        } catch (LinkageError e) {
            PatchLogger.PARAMETERS.warn("INSTRUMENT PROVIDER_UNAVAILABLE " + name + " " + e);
        }
    }
}
