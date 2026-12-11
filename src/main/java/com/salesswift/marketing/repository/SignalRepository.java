package com.salesswift.marketing.repository;

import com.salesswift.marketing.entity.Signal;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SignalRepository extends JpaRepository<Signal, Long> {
    List<Signal> findByAccountIdOrderByDateFoundDesc(Long accountId);
}
