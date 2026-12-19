package com.audisub.controller.api;

import android.os.Bundle;
import android.os.IBinder;
import com.audisub.controller.api.ISubStateCallback;

interface ISubControl {
    int getApiVersion();
    Bundle getState();
    void registerCallback(ISubStateCallback callback);
    void unregisterCallback(ISubStateCallback callback);

    int setSub(boolean on);
    int setBass(int level);
    int adjustBass(int delta);
    int setBypass(boolean on);
    int applyPreset(int index);
    int reconnect();

    void retainLink(IBinder token);
    void releaseLink(IBinder token);
}
