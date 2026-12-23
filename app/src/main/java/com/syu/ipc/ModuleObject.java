package com.syu.ipc;

/**
 * 与 com.syu.ms / com.syu.canbus 中 com.syu.ipc.ModuleObject 字段顺序保持一致。
 * 注意：该类在原 APK 中不是 Parcelable，由 IRemoteModule 手工读写。
 */
public class ModuleObject {
    public float[] flts;
    public int[] ints;
    public String[] strs;

    public static boolean checkInts(ModuleObject obj, int min) {
        return obj != null && obj.ints != null && obj.ints.length >= min;
    }

    public static int get(ModuleObject obj, int valueIfNotOk) {
        if (obj != null && obj.ints != null && obj.ints.length >= 1) {
            return obj.ints[0];
        }
        return valueIfNotOk;
    }

    public static String get(ModuleObject obj, String valueIfNotOk) {
        if (obj != null && obj.strs != null && obj.strs.length >= 1) {
            return obj.strs[0];
        }
        return valueIfNotOk;
    }
}
