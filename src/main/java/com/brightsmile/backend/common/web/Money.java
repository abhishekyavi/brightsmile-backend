package com.brightsmile.backend.common.web;

import java.math.BigDecimal;

public final class Money {

    private Money() {
    }

    /** 50000 paise becomes "500.00". */
    public static String rupees(long paise) {
        return BigDecimal.valueOf(paise, 2).toPlainString();
    }
}
