package com.primepay.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A bill issuer / operator for a category (e.g. an electricity board, a credit-card issuer). Operators are data,
 * so new categories are added by seeding rows. Each operator names its consumer field and an optional flat fee.
 */
@Getter
@Entity
@Table(name = "pp_billers")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Biller {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 30)
    private String category;

    /** BILL (pay a due bill) or RECHARGE (prepaid top-up, customer-chosen amount). Separates the two pickers. */
    @Column(name = "service_type", nullable = false, length = 20)
    private String serviceType = "BILL";

    @Column(name = "biller_code", nullable = false, unique = true, length = 30)
    private String billerCode;

    @Column(nullable = false, length = 120)
    private String name;

    @Setter
    @Column(nullable = false)
    private boolean enabled;

    /** Label for the consumer identifier the customer enters, e.g. "Consumer number", "Subscriber ID". */
    @Column(name = "customer_field_label", length = 60)
    private String customerFieldLabel;

    @Column(name = "customer_field_hint", length = 120)
    private String customerFieldHint;

    /** Flat convenience fee for this operator; null falls back to the bill-payment service fee. */
    @Column(name = "fee_amount", precision = 19, scale = 2)
    private BigDecimal feeAmount;
}
