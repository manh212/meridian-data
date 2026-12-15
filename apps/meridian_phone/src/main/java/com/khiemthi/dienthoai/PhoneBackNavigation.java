package com.khiemthi.dienthoai;

import java.util.function.Supplier;

final class PhoneBackNavigation {
    private Runnable unregister;

    void update(boolean hasInnerBack, Supplier<Runnable> register) {
        if (!hasInnerBack) {
            clear();
        } else if (unregister == null) {
            unregister = register.get();
        }
    }

    void clear() {
        Runnable cancel = unregister;
        unregister = null;
        if (cancel != null) cancel.run();
    }

    static void dispatch(boolean hasInnerBack, Runnable innerBack, Runnable systemBack) {
        if (hasInnerBack) innerBack.run();
        else systemBack.run();
    }
}
