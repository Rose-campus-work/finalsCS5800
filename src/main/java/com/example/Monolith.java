package com.example;

import java.util.*;

public class Monolith 
{
    // 1. SINGLETON PATTERN: Centralized application configuration
    static class AppConfig 
    {
        private static AppConfig instance;
        private final double taxRate = 0.08;
        private AppConfig() {}

        public static synchronized AppConfig getInstance() 
        {
            if (instance == null) instance = new AppConfig();
            return instance;
        }

        public double getTaxRate() { return taxRate; }
    }

    // 2. DECORATOR PATTERN: Dynamically add features/costs to order items
    interface OrderItem 
    {
        String getDescription();
        double getCost();
    }

    static class BaseProduct implements OrderItem 
    {
        private final String name;
        private final double price;
        public BaseProduct(String name, double price) { this.name = name; this.price = price; }
        public String getDescription() { return name; }
        public double getCost() { return price; }
    }

    abstract static class ItemDecorator implements OrderItem 
    {
        protected final OrderItem wrapped;
        public ItemDecorator(OrderItem wrapped) { this.wrapped = wrapped; }
    }

    static class GiftWrapDecorator extends ItemDecorator 
    {
        public GiftWrapDecorator(OrderItem wrapped) { super(wrapped); }
        public String getDescription() { return wrapped.getDescription() + " + Gift Wrap"; }
        public double getCost() { return wrapped.getCost() + 5.00; }
    }

    // 3. BUILDER PATTERN: Step-by-step construction of complex Order objects
    static class Order 
    {
        final String orderId;
        final String customerEmail;
        final List<OrderItem> items;
        final boolean expressShipping;

        private Order(Builder b) 
        {
            this.orderId = b.orderId;
            this.customerEmail = b.customerEmail;
            this.items = List.copyOf(b.items);
            this.expressShipping = b.expressShipping;
        }

        static class Builder 
        {
            private final String orderId;
            private String customerEmail = "guest@example.com";
            private final List<OrderItem> items = new ArrayList<>();
            private boolean expressShipping = false;

            public Builder(String orderId) { this.orderId = orderId; }
            public Builder email(String email) { this.customerEmail = email; return this; }
            public Builder addItem(OrderItem item) { this.items.add(item); return this; }
            public Builder express(boolean express) { this.expressShipping = express; return this; }
            public Order build() { return new Order(this); }
        }
    }

    // 4. STRATEGY PATTERN: Interchangeable discount calculation algorithms
    interface PricingStrategy 
    {
        double applyDiscount(double subtotal);
    }

    static class RegularPricing implements PricingStrategy 
    {
        public double applyDiscount(double subtotal) { return subtotal; }
    }

    static class VipPricing implements PricingStrategy 
    {
        public double applyDiscount(double subtotal) { return subtotal * 0.85; } // 15% off
    }

    // 5. CHAIN OF RESPONSIBILITY PATTERN: Sequential order validation pipeline
    abstract static class ValidationHandler 
    {
        protected ValidationHandler next;
        public ValidationHandler setNext(ValidationHandler next) { this.next = next; return next; }
        public void validate(Order order) 
        {
            check(order);
            if (next != null) next.validate(order);
        }
        protected abstract void check(Order order);
    }

    static class NonEmptyOrderValidator extends ValidationHandler 
    {
        protected void check(Order order) 
        {
            if (order.items.isEmpty()) throw new IllegalStateException("Order has no items.");
        }
    }

    static class FraudCheckValidator extends ValidationHandler 
    {
        protected void check(Order order) 
        {
            if (order.customerEmail.endsWith("@fraud.test")) throw new SecurityException("Blocked email.");
        }
    }

    // 6. ADAPTER PATTERN: Adapts a third-party payment SDK to internal PaymentGateway interface
    interface PaymentGateway 
    {
        boolean pay(String orderId, double amount);
    }

    static class LegacyStripeSdk 
    {
        public String executeCharge(int cents, String ref) 
        {
            return "CHARGE_OK:" + ref + ":" + cents;
        }
    }

    static class StripePaymentAdapter implements PaymentGateway 
    {
        private final LegacyStripeSdk sdk = new LegacyStripeSdk();
        public boolean pay(String orderId, double amount) 
        {
            int cents = (int) Math.round(amount * 100);
            return sdk.executeCharge(cents, orderId).startsWith("CHARGE_OK");
        }
    }

    // 7. OBSERVER PATTERN: Notify multiple services upon order confirmation
    interface OrderObserver 
    {
        void onOrderConfirmed(Order order, double totalCharged);
    }

    static class EmailNotifier implements OrderObserver 
    {
        public void onOrderConfirmed(Order order, double total) 
        {
            System.out.println("[Email] Sent receipt to " + order.customerEmail + " for $" + String.format("%.2f", total));
        }
    }

    static class WarehouseNotifier implements OrderObserver 
    {
        public void onOrderConfirmed(Order order, double total) 
        {
            System.out.println("[Warehouse] Queued shipment for Order " + order.orderId + " (Express: " + order.expressShipping + ")");
        }
    }

    // FACADE PATTERN: Simplified interface for order processing
    static class InitialOrderService 
    {
        private final List<OrderObserver> observers = new ArrayList<>();
        public void addObserver(OrderObserver obs) { observers.add(obs); }

        public void process(Order order, PricingStrategy pricing) {
            ValidationHandler validator = new NonEmptyOrderValidator();
            validator.setNext(new FraudCheckValidator());
            validator.validate(order);

            double subtotal = order.items.stream().mapToDouble(OrderItem::getCost).sum();
            double discounted = pricing.applyDiscount(subtotal);
            double total = discounted * (1 + AppConfig.getInstance().getTaxRate()) + (order.expressShipping ? 15.0 : 0.0);

            PaymentGateway gateway = new StripePaymentAdapter();
            if (gateway.pay(order.orderId, total)) 
            {
                observers.forEach(o -> o.onOrderConfirmed(order, total));
            }
        }
    }
}
