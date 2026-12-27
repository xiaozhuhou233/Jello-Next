package io.github.sst.remake.data.bus;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * High-throughput event bus with O(1) flattened dispatch-array caching per event class
 * (zero Map.entrySet iteration, zero isAssignableFrom scans, zero iterator allocations on hot render/tick paths).
 */
public class EventBus {

    private static final Subscriber[] EMPTY = new Subscriber[0];

    private final Map<Class<?>, List<Subscriber>> subscribers = new ConcurrentHashMap<>();
    private final Map<Class<?>, Subscriber[]> dispatchCache = new ConcurrentHashMap<>();

    public void register(Object listener) {
        boolean changed = false;
        for (Method method : listener.getClass().getDeclaredMethods()) {
            Subscribe annotation = method.getAnnotation(Subscribe.class);
            if (annotation == null) continue;

            Class<?>[] params = method.getParameterTypes();
            if (params.length != 1) {
                throw new IllegalStateException(
                        "@Subscribe method must have exactly one parameter: " + method
                );
            }

            Class<?> eventType = params[0];
            method.setAccessible(true);

            Subscriber subscriber = new Subscriber(
                    listener,
                    method,
                    annotation.priority()
            );

            List<Subscriber> list = subscribers.computeIfAbsent(eventType, k -> new CopyOnWriteArrayList<>());
            list.add(subscriber);
            list.sort(Comparator.comparingInt(Subscriber::getPriority).reversed());
            changed = true;
        }
        if (changed) {
            dispatchCache.clear();
        }
    }

    public void unregister(Object listener) {
        boolean changed = false;
        for (List<Subscriber> list : subscribers.values()) {
            if (list.removeIf(sub -> sub.listener == listener)) {
                changed = true;
            }
        }
        if (changed) {
            dispatchCache.clear();
        }
    }

    public boolean hasSubscribers(Class<?> eventClass) {
        return resolveDispatch(eventClass).length > 0;
    }

    public void call(Object event) {
        Subscriber[] arr = resolveDispatch(event.getClass());
        for (int i = 0; i < arr.length; i++) {
            Subscriber subscriber = arr[i];
            try {
                subscriber.method.invoke(subscriber.listener, event);
            } catch (Exception e) {
                throw new RuntimeException(
                        "Failed to invoke event handler: " + subscriber.method, e
                );
            }
        }
    }

    private Subscriber[] resolveDispatch(Class<?> eventClass) {
        Subscriber[] cached = dispatchCache.get(eventClass);
        if (cached != null) {
            return cached;
        }
        List<Subscriber> matched = null;
        for (Map.Entry<Class<?>, List<Subscriber>> entry : subscribers.entrySet()) {
            if (!entry.getKey().isAssignableFrom(eventClass)) continue;
            List<Subscriber> list = entry.getValue();
            if (list.isEmpty()) continue;
            if (matched == null) matched = new ArrayList<>(list.size());
            matched.addAll(list);
        }
        Subscriber[] resolved;
        if (matched == null || matched.isEmpty()) {
            resolved = EMPTY;
        } else {
            if (matched.size() > 1) {
                matched.sort(Comparator.comparingInt(Subscriber::getPriority).reversed());
            }
            resolved = matched.toArray(new Subscriber[0]);
        }
        dispatchCache.put(eventClass, resolved);
        return resolved;
    }

    private static class Subscriber {
        public final Object listener;
        public final Method method;
        public final Priority priority;

        public Subscriber(Object listener, Method method, Priority priority) {
            this.listener = listener;
            this.method = method;
            this.priority = priority;
        }

        public int getPriority() {
            return priority.ordinal();
        }
    }
}
