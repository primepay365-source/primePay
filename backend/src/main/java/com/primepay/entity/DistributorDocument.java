package com.primepay.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** An uploaded file for a registration. Only PROFILE_PHOTO for now (one per type). */
@Getter
@Entity
@Table(name = "pp_distributor_documents")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DistributorDocument extends AuditableEntity {
    public static final String PROFILE_PHOTO = "PROFILE_PHOTO";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "registration_id", nullable = false)
    private DistributorRegistration registration;

    @Column(name = "document_type", nullable = false, length = 30)
    private String documentType;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(nullable = false, length = 64)
    private String sha256;

    @Column(nullable = false)
    private byte[] data;

    public DistributorDocument(DistributorRegistration registration, String documentType) {
        this.registration = registration;
        this.documentType = documentType;
    }

    public void replace(String contentType, byte[] data, String sha256) {
        this.contentType = contentType;
        this.data = data;
        this.sizeBytes = data.length;
        this.sha256 = sha256;
    }
}
