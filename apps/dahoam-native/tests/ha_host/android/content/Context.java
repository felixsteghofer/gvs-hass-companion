package android.content;
import java.lang.reflect.*;
import java.util.*;
public class Context {
    private final Map<String, Map<String, String>> stores=new HashMap<>();
    public SharedPreferences getSharedPreferences(String name, int mode) {
        Map<String, String> data=stores.computeIfAbsent(name, k->new HashMap<>());
        SharedPreferences.Editor editor=(SharedPreferences.Editor) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{SharedPreferences.Editor.class}, (p, m, a)->{
            switch (m.getName()) {
                case "putString":
                    data.put((String) a[0], (String) a[1]);
                    return p;
                case "clear":
                    data.clear();
                    return p;
                case "remove":
                    data.remove(a[0]);
                    return p;
                case "commit":
                    return true;
                default:
                    return null;
            }
        });
        return (SharedPreferences) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{SharedPreferences.class}, (p, m, a)->{
            switch (m.getName()) {
                case "getString":
                    return data.getOrDefault(a[0], (String) a[1]);
                case "contains":
                    return data.containsKey(a[0]);
                case "edit":
                    return editor;
                default:
                    throw new UnsupportedOperationException(m.getName());
            }
        });
    }
}
