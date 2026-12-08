package com.primepay.billpay;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * An accepted, synthetic bill record used by the mock bill enquiry (no real provider). A consumer number not in
 * this table returns no bill. status = DUE | PAID | EXPIRED; payOutcome drives the simulated payment result
 * (SUCCESS | FAILED | PENDING | PENDING_FAIL).
 */
@Getter
@Entity
@Table(name = "pp_bill_test_records")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BillTestRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "biller_id", nullable = false)
    private Long billerId;

    @Column(name = "consumer_number", nullable = false, length = 40)
    private String consumerNumber;

    @Column(name = "customer_name", nullable = false, length = 160)
    private String customerName;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "pay_outcome", nullable = false, length = 20)
    private String payOutcome;
}
