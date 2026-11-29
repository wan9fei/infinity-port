package net.jhjack.infinity.registry;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Tiny reflection helper. Every reflective access in this mod goes through here so a failure
 * produces one clear, prefixed exception instead of a bare
 * {@link java.lang.reflect.InaccessibleObjectException} deep in a call stack.
 *
 * <p>Minecraft 26.x is unobfuscated and every Fabric mod (and Minecraft itself) lives on the plain
 * classpath / in the unnamed module, so {@code setAccessible(true)} is permitted for both
 * {@code private} fields and {@code protected} members of {@code net.minecraft.*} classes.
 */
public final class Reflect {

    private static final String PREFIX = "[infinity/reflect] ";

    private Reflect() {}

    /** Locates a field by name, walking up the class hierarchy. */
    public static Field field(Class<?> owner, String name) {
        Class<?> cursor = owner;
        while (cursor != null) {
            try {
                Field f = cursor.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                cursor = cursor.getSuperclass();
            }
        }
        throw new IllegalStateException(PREFIX + "field '" + name + "' not found on " + owner.getName());
    }

    @SuppressWarnings("unchecked")
    public static <T> T get(Object target, String name) {
        try {
            return (T) field(target.getClass(), name).get(target);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(
                    PREFIX + "cannot read field '" + name + "' of " + target.getClass().getName(), e);
        }
    }

    public static void set(Object target, String name, Object value) {
        try {
            field(target.getClass(), name).set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(
                    PREFIX + "cannot write field '" + name + "' of " + target.getClass().getName(), e);
        }
    }

    /** Invokes a static no-arg method (used for {@code MappedRegistry$TagSet.unbound()}). */
    public static Object callStatic(Class<?> owner, String name) {
        try {
            Method m = owner.getDeclaredMethod(name);
            m.setAccessible(true);
            return m.invoke(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(
                    PREFIX + "cannot invoke static " + owner.getName() + "." + name + "()", e);
        }
    }

    /** Locates a method by name and parameter types, walking up the class hierarchy. */
    public static Method method(Class<?> owner, String name, Class<?>... paramTypes) {
        Class<?> cursor = owner;
        while (cursor != null) {
            try {
                Method m = cursor.getDeclaredMethod(name, paramTypes);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {
                cursor = cursor.getSuperclass();
            }
        }
        throw new IllegalStateException(PREFIX + "method '" + name + "' not found on " + owner.getName());
    }
}
