package com.workshop.loanservice.repository;

import com.workshop.loanservice.entity.LoanAccount;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface LoanAccountRepository extends JpaRepository<LoanAccount, Long> {

    @Override
    @EntityGraph(attributePaths = {"borrower", "product"})
    List<LoanAccount> findAll(Sort sort);

    @EntityGraph(attributePaths = {"borrower", "product"})
    Optional<LoanAccount> findByAccountNumber(String accountNumber);

    @EntityGraph(attributePaths = {"borrower", "product"})
    List<LoanAccount> findByBorrowerId(Long borrowerId);

    boolean existsByAccountNumber(String accountNumber);
}
