package com.primepay.service;

import com.primepay.entity.DistributorAgreement;
import com.primepay.entity.DistributorBankDetails;
import com.primepay.entity.DistributorKycDetails;
import com.primepay.entity.DistributorRegistration;
import com.primepay.entity.DistributorRegistrationHistory;
import com.primepay.model.DistributorRegistrationDetails;
import com.primepay.model.DistributorRegistrationStatusResponse;
import com.primepay.model.DistributorRegistrationSummary;
import com.primepay.util.ContactNormalizer;
import java.util.List;

/** Entity to response mapping. Sensitive numbers only ever leave masked. */
final class DistributorRegistrationMapper {
    private DistributorRegistrationMapper() {
    }

    static DistributorRegistrationSummary summary(DistributorRegistration r) {
        return new DistributorRegistrationSummary(r.getId(), r.getRegistrationRef(), r.getTargetRole(), r.fullName(), r.getBusinessName(),
                ContactNormalizer.maskMobile(r.getMobile()), ContactNormalizer.maskEmail(r.getEmail()), r.getStatus(),
                r.getDistributorCode(), r.getParent().getAccountCode(), r.getCreatedAt(), r.getSubmittedAt());
    }

    static DistributorRegistrationDetails details(DistributorRegistration r, DistributorKycDetails kyc, DistributorBankDetails bank,
                                                  DistributorAgreement agreement, boolean hasPhoto) {
        DistributorRegistrationDetails.Personal personal = new DistributorRegistrationDetails.Personal(
                r.getFirstName(), r.getLastName(), r.getEmail(), r.getEmailVerifiedAt() != null, r.getMobile(),
                r.getMobileVerifiedAt() != null, r.getAlternateMobile(), r.getBusinessName(), r.getBusinessAddress(), hasPhoto);
        DistributorRegistrationDetails.Kyc kycView = kyc == null ? null : new DistributorRegistrationDetails.Kyc(
                "XXXX XXXX " + kyc.getAadhaarLast4(), kyc.getNameOnAadhaar(), kyc.getDateOfBirth(), kyc.getAadhaarVerifiedAt() != null,
                kyc.getPanMasked(), kyc.getNameOnPan(), kyc.getPanVerifiedAt() != null, kyc.getPanRegisteredName(), kyc.getVerificationMode());
        DistributorRegistrationDetails.Bank bankView = bank == null ? null : new DistributorRegistrationDetails.Bank(
                "XXXXXX" + bank.getAccountLast4(), bank.getIfsc(), bank.getAccountType(), bank.getHolderName(), bank.getBankName(),
                bank.getBranch(), bank.getCity(), bank.getIfscVerifiedAt() != null, bank.getAccountVerifiedAt() != null,
                bank.getRegisteredName(), bank.getVerificationMode());
        List<DistributorRegistrationDetails.Velocity> velocity = r.getVelocityLimits().stream()
                .map(v -> new DistributorRegistrationDetails.Velocity(v.getDirection(), v.getMinTxn(), v.getMaxTxn(),
                        v.getDailyVolume(), v.getMonthlyVolume()))
                .toList();
        List<DistributorRegistrationDetails.Commission> commissions = r.getCommissions().stream()
                .map(c -> new DistributorRegistrationDetails.Commission(c.getServiceCode(), c.getCommissionType(), c.getCommissionValue()))
                .toList();
        DistributorRegistrationDetails.Agreement agreementView = agreement == null ? null
                : new DistributorRegistrationDetails.Agreement(agreement.getAgreementVersion(), agreement.getAcceptedAt());
        return new DistributorRegistrationDetails(r.getId(), r.getRegistrationRef(), r.getTargetRole(), r.getStatus(), r.getParent().getId(),
                r.getParent().getAccountCode(), personal, kycView, bankView, velocity, commissions, agreementView,
                r.getDistributorCode(), r.getAccountId(), r.getOnboardingId(), r.getCreatedAt(), r.getCreatedBy(),
                r.getUpdatedAt(), r.getUpdatedBy(), r.getSubmittedAt(), r.getDecidedAt(), r.getDecisionNote());
    }

    static DistributorRegistrationStatusResponse.HistoryEntry history(DistributorRegistrationHistory h) {
        return new DistributorRegistrationStatusResponse.HistoryEntry(h.getFromStatus(), h.getToStatus(), h.getNote(), h.getChangedAt());
    }

    /** "ABCPE1234F" -> "XXXXX1234F"; enough to recognise, not enough to reuse. */
    static String maskPan(String pan) {
        return "XXXXX" + pan.substring(5);
    }
}
