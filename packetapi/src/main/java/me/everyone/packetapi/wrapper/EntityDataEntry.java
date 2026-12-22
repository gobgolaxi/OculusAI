package me.everyone.packetapi.wrapper;

import java.util.Objects;

/**
 * Version-agnostic entity metadata entry (SynchedEntityData index + logical serializer kind + value).
 */
public record EntityDataEntry(int index, DataType type, Object value) {

    public enum DataType {
        BYTE,
        INT,
        FLOAT,
        STRING,
        BOOLEAN,
        POSE,
        COMPONENT,
        OPTIONAL_COMPONENT,
        VECTOR3F
    }

    public EntityDataEntry {
        Objects.requireNonNull(type, "type");
    }

    public static EntityDataEntry ofByte(int index, byte value) {
        return new EntityDataEntry(index, DataType.BYTE, value);
    }

    public static EntityDataEntry ofInt(int index, int value) {
        return new EntityDataEntry(index, DataType.INT, value);
    }

    public static EntityDataEntry ofFloat(int index, float value) {
        return new EntityDataEntry(index, DataType.FLOAT, value);
    }

    public static EntityDataEntry ofString(int index, String value) {
        return new EntityDataEntry(index, DataType.STRING, value);
    }

    public static EntityDataEntry ofBoolean(int index, boolean value) {
        return new EntityDataEntry(index, DataType.BOOLEAN, value);
    }

    public static EntityDataEntry ofPose(int index, EntityPose pose) {
        return new EntityDataEntry(index, DataType.POSE, Objects.requireNonNull(pose, "pose"));
    }

    public static EntityDataEntry ofComponent(int index, String text) {
        return new EntityDataEntry(index, DataType.COMPONENT, text);
    }

    public static EntityDataEntry ofOptionalComponent(int index, String text) {
        return new EntityDataEntry(index, DataType.OPTIONAL_COMPONENT, text);
    }

    public static EntityDataEntry ofVector3f(int index, float x, float y, float z) {
        return new EntityDataEntry(index, DataType.VECTOR3F, new float[]{x, y, z});
    }
}
