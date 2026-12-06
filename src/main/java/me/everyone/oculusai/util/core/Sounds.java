package me.everyone.oculusai.util.core;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;

public final class Sounds {

    private Sounds() {
    }

    public static Sound find(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String raw = name.trim();
        String keyForm = raw.toLowerCase(Locale.ROOT).replace('_', '.');
        try {
            NamespacedKey key = NamespacedKey.fromString(keyForm);
            if (key != null) {
                Sound sound = Registry.SOUNDS.get(key);
                if (sound != null) {
                    return sound;
                }
            }
        } catch (Throwable ignored) {
        }

        String enumName = raw.toUpperCase(Locale.ROOT).replace('.', '_');
        try {
            Field field = Sound.class.getField(enumName);
            Object value = field.get(null);
            if (value instanceof Sound sound) {
                return sound;
            }
        } catch (Throwable ignored) {
        }
        try {
            Method valueOf = Sound.class.getMethod("valueOf", String.class);
            Object value = valueOf.invoke(null, enumName);
            if (value instanceof Sound sound) {
                return sound;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static Sound firstOf(Sound fallback, String... names) {
        for (String name : names) {
            Sound found = find(name);
            if (found != null) {
                return found;
            }
        }
        return fallback;
    }
}
