package android.os;

import java.util.HashMap;
import java.util.Map;

/** Host test double for only the Bundle copy/key operations used by AccountRequestOptions. */
public class Bundle {
    private final Map<String, Object> values = new HashMap<>();
    public Bundle() { }
    public Bundle(Bundle original) { values.putAll(original.values); }
    public void putInt(String key, int value) { values.put(key, value); }
    public int getInt(String key) { return (Integer) values.get(key); }
    public void putString(String key, String value) { values.put(key, value); }
    public String getString(String key) { return (String) values.get(key); }
}
