/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.server;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;

/**
 * The real server code sits in a nested jar and gets its own class loader. The client Steam Bridge
 * jar uses the same package names, so with both in mods forge and neoforge would refuse to start
 * (split packages). Classes found in the nested jar are loaded here first, everything else (netty,
 * jna, gson, log4j, the loader) comes from the game.
 */
final class Boot {
    private static final String CORE = "/steambridge/server/core.jar";
    private static boolean started;

    private Boot() {}

    static synchronized void start(String loader) {
        if (started) return;
        started = true;
        try (InputStream in = Boot.class.getResourceAsStream(CORE)) {
            if (in == null) throw new IOException("missing " + CORE);
            CoreLoader core = new CoreLoader(read(in), Boot.class.getClassLoader());
            Class.forName("steambridge.dedicated.ServerGateway", true, core)
                    .getMethod("boot", String.class)
                    .invoke(null, loader);
        } catch (Throwable failure) {
            org.apache.logging.log4j.LogManager.getLogger("steambridge")
                    .error("[SteamBridge] Failed to load Steam Bridge Server", failure);
        }
    }

    private static Map<String, byte[]> read(InputStream source) throws IOException {
        Map<String, byte[]> entries = new HashMap<>();
        try (JarInputStream jar = new JarInputStream(source)) {
            JarEntry entry;
            byte[] buffer = new byte[16384];
            while ((entry = jar.getNextJarEntry()) != null) {
                if (entry.isDirectory()) continue;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int n;
                while ((n = jar.read(buffer)) > 0) out.write(buffer, 0, n);
                entries.put(entry.getName(), out.toByteArray());
            }
        }
        return entries;
    }

    static final class CoreLoader extends ClassLoader {
        static {
            registerAsParallelCapable();
        }

        private final Map<String, byte[]> entries;

        CoreLoader(Map<String, byte[]> entries, ClassLoader parent) {
            super(parent);
            this.entries = entries;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> type = findLoadedClass(name);
                if (type == null) {
                    byte[] bytes = entries.get(name.replace('.', '/') + ".class");
                    type =
                            bytes != null
                                    ? defineClass(name, bytes, 0, bytes.length)
                                    : super.loadClass(name, false);
                }
                if (resolve) resolveClass(type);
                return type;
            }
        }

        @Override
        public InputStream getResourceAsStream(String name) {
            byte[] bytes = entries.get(strip(name));
            return bytes != null ? new ByteArrayInputStream(bytes) : super.getResourceAsStream(name);
        }

        @Override
        public URL getResource(String name) {
            URL own = findResource(name);
            return own != null ? own : super.getResource(name);
        }

        @Override
        protected URL findResource(String name) {
            final byte[] bytes = entries.get(strip(name));
            if (bytes == null) return null;
            try {
                return new URL(
                        null,
                        "steambridge-core:/" + strip(name),
                        new URLStreamHandler() {
                            @Override
                            protected URLConnection openConnection(URL url) {
                                return new URLConnection(url) {
                                    @Override
                                    public void connect() {}

                                    @Override
                                    public InputStream getInputStream() {
                                        return new ByteArrayInputStream(bytes);
                                    }
                                };
                            }
                        });
            } catch (java.net.MalformedURLException bad) {
                return null;
            }
        }

        @Override
        protected Enumeration<URL> findResources(String name) {
            URL own = findResource(name);
            return own == null
                    ? Collections.<URL>emptyEnumeration()
                    : Collections.enumeration(Collections.singletonList(own));
        }

        private static String strip(String name) {
            return name.startsWith("/") ? name.substring(1) : name;
        }
    }
}
