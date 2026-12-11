package com.primepay.service;

import com.primepay.entity.AgentAccount;
import com.primepay.entity.DistributorOnboarding;
import com.primepay.entity.TransactionLimit;
import com.primepay.exception.BusinessException;
import com.primepay.exception.ErrorCode;
import com.primepay.model.AccountRole;
import com.primepay.model.AccountStatus;
import com.primepay.repository.DistributorOnboardingRepository;
import com.primepay.repository.TransactionLimitRepository;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Platform Admin review of onboarding applications. Approval activates the account and creates its wallet. */
@Service
public class ApprovalService {
    private final DistributorOnboardingRepository onboardings;
    private final WalletService wallets;
    private final TransactionLimitRepository limits;
    private final UserService users;
    private final NotificationService notifications;
    private final AuditService audit;
    private final org.springframework.context.ApplicationEventPublisher events;

    public ApprovalService(DistributorOnboardingRepository onboardings, WalletService wallets, TransactionLimitRepository limits,
                           UserService users, NotificationService notifications, AuditService audit,
                           org.springframework.context.ApplicationEventPublisher events) {
        this.events = events;
        this.onboardings = onboardings;
        this.wallets = wallets;
        this.limits = limits;
        this.users = users;
        this.notifications = notifications;
        this.audit = audit;
    }

    public record Application(Long id, Long accountId, String accountCode, String fullName, String role, String submittedBy,
                              String mobile, String alternateMobile, String email, String dateOfBirth, String address,
                              String nameOnAadhaar, String aadhaarLastFour, String nameOnPan, String panLastFour,
                              String bankAccountHolder, String bankName, String bankIfsc, String bankAccountLastFour,
                              BigDecimal velocityPayinPerTxn, BigDecimal velocityPayinDaily,
                              BigDecimal velocityPayoutPerTxn, BigDecimal velocityPayoutDaily,
                              BigDecimal commissionPayin, BigDecimal commissionPayout, BigDecimal commissionBillPayment,
                              boolean mobileVerified, boolean emailVerified, boolean aadhaarVerified, boolean panVerified, boolean ifscVerified,
                              String agreementVersion, OffsetDateTime agreementAcceptedAt, String status, OffsetDateTime submittedAt,
                              String decisionNote, OffsetDateTime decidedAt) {
    }

    @Transactional(readOnly = true)
    public List<Application> list(AgentAccount actor) {
        return onboardings.findAll().stream()
                .filter(o -> actor.getRole() == AccountRole.ADMIN || o.getCreatedBy().getId().equals(actor.getId()))
                .sorted(Comparator.comparing(DistributorOnboarding::getSubmittedAt).reversed())
                .map(ApprovalService::view)
                .toList();
    }

    @Transactional
    public Application decide(AgentAccount admin, Long id, boolean approve, String note) {
        if (admin.getRole() != AccountRole.ADMIN) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "Only a Platform Admin can approve applications.");
        }
        if (!approve && (note == null || note.isBlank())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Add a note explaining the rejection.");
        }
        DistributorOnboarding application = onboardings.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Application not found."));
        if (!"SUBMITTED".equals(application.getStatus())) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "This application was already decided.");
        }
        AgentAccount account = application.getDistributor();
        AccountStatus previous = account.getStatus();
        application.decide(approve, admin.getId(), note);
        if (approve) {
            account.changeStatus(AccountStatus.ACTIVE);
            wallets.getOrCreate(account);
            // The velocity values captured in step 4 become this user's transfer/service limits. PAYIN limits apply to
            // wallet top-ups (ADD_FUNDS, WALLET_LOAD); PAYOUT limits apply to withdrawals and wallet transfers.
            provisionLimit(account.getId(), "ADD_FUNDS", application.getVelocityPayinPerTxn(), application.getVelocityPayinDaily(), admin.getId());
            provisionLimit(account.getId(), "WALLET_LOAD", application.getVelocityPayinPerTxn(), application.getVelocityPayinDaily(), admin.getId());
            provisionLimit(account.getId(), "PAYOUT", application.getVelocityPayoutPerTxn(), application.getVelocityPayoutDaily(), admin.getId());
            provisionLimit(account.getId(), "WALLET_TRANSFER", application.getVelocityPayoutPerTxn(), application.getVelocityPayoutDaily(), admin.getId());
            // Commission captured in step 4 is recorded against the account (global rules stay admin-managed).
            audit.record(admin, "ONBOARD_COMMISSION", "USER", account.getAccountCode(),
                    "payin=" + application.getCommissionPayin() + "% payout=" + application.getCommissionPayout()
                            + "% bill=" + application.getCommissionBillPayment() + "%");
        } else {
            account.changeStatus(AccountStatus.REJECTED);
        }
        users.recordStatus(account.getId(), previous, account.getStatus(), approve ? "Application approved" : note, admin.getId());
        audit.record(admin, approve ? "ONBOARD_APPROVE" : "ONBOARD_REJECT", "USER", account.getAccountCode(), note);
        notifications.notify(application.getCreatedBy().getId(), NotificationService.ACCOUNT,
                approve ? "Application approved" : "Application rejected",
                account.getAccountCode() + " · " + application.getFullName() + (approve ? " is now active." : " was rejected: " + note),
                "/users/" + account.getId());
        if (approve) {
            notifications.notify(account.getId(), NotificationService.ACCOUNT, "Welcome to PrimePay",
                    "Your " + AccountService.label(account.getRole()) + " account " + account.getAccountCode() + " was approved and is now active.", "/dashboard");
        }
        // Listeners in the same transaction, e.g. the step-by-step Distributor registration records the decision.
        events.publishEvent(new com.primepay.model.OnboardingDecidedEvent(application.getId(), account.getId(), approve, note, admin.getId()));
        return view(application);
    }

    private void provisionLimit(Long accountId, String serviceCode, BigDecimal perTxn, BigDecimal daily, Long adminId) {
        if (perTxn == null || daily == null) {
            return;
        }
        TransactionLimit limit = limits.findByScopeAndAccountIdAndServiceCode("USER", accountId, serviceCode)
                .orElseGet(() -> TransactionLimit.forUser(accountId, serviceCode));
        limit.update(BigDecimal.ONE, perTxn, daily, daily.multiply(BigDecimal.valueOf(30)), 1000, 25000, null, adminId);
        limits.save(limit);
    }

    private static Application view(DistributorOnboarding o) {
        return new Application(o.getId(), o.getDistributor().getId(), o.getDistributor().getAccountCode(), o.getFullName(),
                o.getDistributor().getRole().name(), o.getCreatedBy().getAccountCode(),
                o.getMobile(), o.getAlternateMobile(), o.getEmail(), o.getDateOfBirth() == null ? null : o.getDateOfBirth().toString(), o.getAddress(),
                o.getNameOnAadhaar(), o.getAadhaarLastFour(), o.getNameOnPan(), o.getPanLastFour(),
                o.getBankAccountHolder(), o.getBankName(), o.getBankIfsc(), o.getBankAccountLastFour(),
                o.getVelocityPayinPerTxn(), o.getVelocityPayinDaily(), o.getVelocityPayoutPerTxn(), o.getVelocityPayoutDaily(),
                o.getCommissionPayin(), o.getCommissionPayout(), o.getCommissionBillPayment(),
                o.isMobileVerified(), o.isEmailVerified(), o.isAadhaarVerified(), o.isPanVerified(), o.isIfscVerified(),
                o.getAgreementVersion(), o.getAgreementAcceptedAt(), o.getStatus(), o.getSubmittedAt(), o.getDecisionNote(), o.getDecidedAt());
    }
}
