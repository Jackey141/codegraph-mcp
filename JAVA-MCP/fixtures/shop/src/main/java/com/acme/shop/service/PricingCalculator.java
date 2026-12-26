package com.acme.shop.service;

import com.acme.shop.model.Order;

/** 价格计算（含税）。 */
public class PricingCalculator {
    private static final double TAX_RATE = 0.13;

    public double calculate(Order order) {
        return order.getAmount() * (1 + TAX_RATE);
    }
}
