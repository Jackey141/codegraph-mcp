package com.acme.shop.util;

import java.util.UUID;

/** ID 生成器。 */
public final class Ids {
    private Ids() {
    }

    public static String nextId() {
        return UUID.randomUUID().toString();
    }
}
