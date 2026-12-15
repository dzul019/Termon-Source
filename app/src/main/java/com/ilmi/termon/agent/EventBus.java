package com.ilmi.termon.agent;

import com.ilmi.termon.Logger;
import com.ilmi.termon.model.Event;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public class EventBus {

    private static EventBus instance;
    private final Map<Event.Type, List<EventListener>> listeners = new ConcurrentHashMap<>();
    private final Map<Event.Type, Event> stickyEvents = new ConcurrentHashMap<>();
    private final List<Event> eventHistory = Collections.synchronizedList(new ArrayList<>());
    private static final int MAX_HISTORY = 100;

    public interface EventListener {
        void onEvent(Event event);
    }

    public static synchronized EventBus getInstance() {
        if (instance == null) {
            instance = new EventBus();
        }
        return instance;
    }

    public void subscribe(Event.Type type, EventListener listener) {
        listeners.computeIfAbsent(type, k -> new CopyOnWriteArrayList<>()).add(listener);
        Event sticky = stickyEvents.get(type);
        if (sticky != null) {
            listener.onEvent(sticky);
        }
    }

    public void unsubscribe(Event.Type type, EventListener listener) {
        List<EventListener> list = listeners.get(type);
        if (list != null) {
            list.remove(listener);
        }
    }

    public void unsubscribeAll(EventListener listener) {
        for (List<EventListener> list : listeners.values()) {
            list.remove(listener);
        }
    }

    public void publish(Event event) {
        if (event == null || event.type == null) return;
        synchronized (eventHistory) {
            eventHistory.add(event);
            while (eventHistory.size() > MAX_HISTORY) {
                eventHistory.remove(0);
            }
        }

        if (event.sticky) {
            stickyEvents.put(event.type, event);
        }

        List<EventListener> list = listeners.get(event.type);
        if (list != null) {
            for (EventListener listener : list) {
                try {
                    listener.onEvent(event);
                } catch (Exception e) {
                    Logger.add("[EventBus] Listener error: " + e.getMessage());
                }
            }
        }
    }

    public Event getStickyEvent(Event.Type type) {
        return stickyEvents.get(type);
    }

    public void clearStickyEvent(Event.Type type) {
        stickyEvents.remove(type);
    }

    public List<Event> getHistory() {
        synchronized (eventHistory) {
            return new ArrayList<>(eventHistory);
        }
    }

    public List<Event> getHistory(int limit) {
        synchronized (eventHistory) {
            int size = eventHistory.size();
            int start = Math.max(0, size - Math.max(0, limit));
            return new ArrayList<>(eventHistory.subList(start, size));
        }
    }

    public List<Event> getHistoryByType(Event.Type type) {
        List<Event> result = new ArrayList<>();
        synchronized (eventHistory) {
            for (Event event : eventHistory) {
                if (event.type == type) {
                    result.add(event);
                }
            }
        }
        return result;
    }

    public void clearHistory() {
        eventHistory.clear();
    }

    public int getListenerCount() {
        int count = 0;
        for (List<EventListener> list : listeners.values()) {
            count += list.size();
        }
        return count;
    }

    public void reset() {
        listeners.clear();
        stickyEvents.clear();
        eventHistory.clear();
    }
}
