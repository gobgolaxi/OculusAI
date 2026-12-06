package me.everyone.oculusai.util.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class ServiceHost {

    private final Logger logger;
    private final Map<Class<? extends Service>, Service> services = new LinkedHashMap<>();
    private final List<Service> enabled = new ArrayList<>();

    public ServiceHost(Logger logger) {
        this.logger = logger;
    }

    public <T extends Service> T add(T service) {
        services.put(service.getClass(), service);
        return service;
    }

    public void enableAll() {
        enabled.clear();
        for (Service service : services.values()) {
            try {
                service.enable();
                enabled.add(service);
            } catch (Throwable failure) {
                logger.log(Level.SEVERE, "Failed to enable " + service.name(), failure);
                disableAll();
                throw failure;
            }
        }
    }

    public void disableAll() {
        List<Service> reversed = new ArrayList<>(enabled);
        enabled.clear();
        Collections.reverse(reversed);
        for (Service service : reversed) {
            try {
                service.disable();
            } catch (Throwable failure) {
                logger.log(Level.SEVERE, "Failed to disable " + service.name(), failure);
            }
        }
    }

    public void reloadAll() {
        for (Service service : services.values()) {
            try {
                service.reload();
            } catch (Throwable failure) {
                logger.log(Level.SEVERE, "Failed to reload " + service.name(), failure);
            }
        }
    }

    public void clear() {
        enabled.clear();
        services.clear();
    }
}
