package com.primepay.support;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SupportTicketRepository extends JpaRepository<SupportTicket, Long> {
    List<SupportTicket> findByAccountIdOrderByIdDesc(Long accountId);

    List<SupportTicket> findAllByOrderByIdDesc();
}
