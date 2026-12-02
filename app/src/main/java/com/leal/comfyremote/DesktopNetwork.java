package com.leal.comfyremote;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Handler;
import java.util.Objects;
import java.util.function.Consumer;

/** Observe the app's default network, including a private Wi-Fi without Internet access. */
final class DesktopNetwork {
    private final ConnectivityManager manager;
    private final Handler handler;
    private final Consumer<Boolean> changed;
    private ConnectivityManager.NetworkCallback callback;
    private Network network;

    DesktopNetwork(Context context, Handler handler, Consumer<Boolean> changed) {
        this.manager = context.getSystemService(ConnectivityManager.class);
        this.handler = handler;
        this.changed = changed;
    }

    boolean available() { return network != null; }

    void start() {
        if (callback != null) return;
        callback = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network next) {
                if (this == callback && !Objects.equals(next, network)) {
                    network = next;
                    changed.accept(true);
                }
            }
            @Override public void onLost(Network lost) {
                if (this == callback && Objects.equals(lost, network)) {
                    network = null;
                    changed.accept(false);
                }
            }
        };
        manager.registerDefaultNetworkCallback(callback, handler);
        network = manager.getActiveNetwork();
        changed.accept(available());
    }

    void stop() {
        if (callback == null) return;
        ConnectivityManager.NetworkCallback previous = callback;
        callback = null;
        network = null;
        manager.unregisterNetworkCallback(previous);
    }
}
