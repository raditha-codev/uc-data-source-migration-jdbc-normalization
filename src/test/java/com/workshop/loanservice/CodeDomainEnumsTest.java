package com.workshop.loanservice;

import com.workshop.loanservice.domain.BorrowerStatus;
import com.workshop.loanservice.domain.LoanStatus;
import com.workshop.loanservice.domain.PaymentStatus;
import com.workshop.loanservice.domain.PaymentType;
import com.workshop.loanservice.domain.PropertyType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** The legacy code → enum → API display string table that replaced LoanService's inline switches. */
class CodeDomainEnumsTest {

    @Test
    void loanStatus() {
        assertThat(LoanStatus.fromCode("ACT")).contains(LoanStatus.ACTIVE);
        assertThat(LoanStatus.fromCode("CLO")).contains(LoanStatus.CLOSED);
        assertThat(LoanStatus.fromCode("DFT")).contains(LoanStatus.DEFAULT);
        assertThat(LoanStatus.fromCode("FRB")).contains(LoanStatus.FORBEARANCE);
        assertThat(LoanStatus.ACTIVE.displayName()).isEqualTo("Active");
        assertThat(LoanStatus.CLOSED.displayName()).isEqualTo("Closed");
        assertThat(LoanStatus.DEFAULT.displayName()).isEqualTo("Default");
        assertThat(LoanStatus.FORBEARANCE.displayName()).isEqualTo("Forbearance");
    }

    @Test
    void borrowerStatus() {
        assertThat(BorrowerStatus.fromCode("ACT")).contains(BorrowerStatus.ACTIVE);
        assertThat(BorrowerStatus.fromCode("INA")).contains(BorrowerStatus.INACTIVE);
        assertThat(BorrowerStatus.ACTIVE.displayName()).isEqualTo("Active");
        assertThat(BorrowerStatus.INACTIVE.displayName()).isEqualTo("Inactive");
    }

    @Test
    void paymentType() {
        assertThat(PaymentType.fromCode("REG")).contains(PaymentType.REGULAR);
        assertThat(PaymentType.fromCode("EXT")).contains(PaymentType.EXTRA);
        assertThat(PaymentType.fromCode("PRT")).contains(PaymentType.PARTIAL);
        assertThat(PaymentType.fromCode("PRE")).contains(PaymentType.PREPAYMENT);
        assertThat(PaymentType.REGULAR.displayName()).isEqualTo("Regular");
        assertThat(PaymentType.EXTRA.displayName()).isEqualTo("Extra");
        assertThat(PaymentType.PARTIAL.displayName()).isEqualTo("Partial");
        assertThat(PaymentType.PREPAYMENT.displayName()).isEqualTo("Prepayment");
    }

    @Test
    void paymentStatus() {
        assertThat(PaymentStatus.fromCode("PST")).contains(PaymentStatus.POSTED);
        assertThat(PaymentStatus.fromCode("REV")).contains(PaymentStatus.REVERSED);
        assertThat(PaymentStatus.fromCode("NSF")).contains(PaymentStatus.NSF);
        assertThat(PaymentStatus.fromCode("PND")).contains(PaymentStatus.PENDING);
        assertThat(PaymentStatus.POSTED.displayName()).isEqualTo("Posted");
        assertThat(PaymentStatus.REVERSED.displayName()).isEqualTo("Reversed");
        assertThat(PaymentStatus.NSF.displayName()).isEqualTo("Non-Sufficient Funds");
        assertThat(PaymentStatus.PENDING.displayName()).isEqualTo("Pending");
    }

    @Test
    void propertyType() {
        assertThat(PropertyType.fromCode("SFR")).contains(PropertyType.SINGLE_FAMILY);
        assertThat(PropertyType.fromCode("CND")).contains(PropertyType.CONDOMINIUM);
        assertThat(PropertyType.fromCode("TWN")).contains(PropertyType.TOWNHOUSE);
        assertThat(PropertyType.fromCode("MFR")).contains(PropertyType.MULTI_FAMILY);
        assertThat(PropertyType.SINGLE_FAMILY.displayName()).isEqualTo("Single Family Residence");
        assertThat(PropertyType.CONDOMINIUM.displayName()).isEqualTo("Condominium");
        assertThat(PropertyType.TOWNHOUSE.displayName()).isEqualTo("Townhouse");
        assertThat(PropertyType.MULTI_FAMILY.displayName()).isEqualTo("Multi-Family Residence");
    }

    @Test
    void fromCodeTrimsAndUppercases() {
        assertThat(PaymentType.fromCode(" ext ")).contains(PaymentType.EXTRA);
        assertThat(PaymentStatus.fromCode("pst ")).contains(PaymentStatus.POSTED);
        assertThat(LoanStatus.fromCode(" act")).contains(LoanStatus.ACTIVE);
        assertThat(PropertyType.fromCode("sfr ")).contains(PropertyType.SINGLE_FAMILY);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "XYZ", "??", "ACTIVE", "Active"})
    void unmappedCodesAreEmptyNeverPassedThrough(String code) {
        assertThat(LoanStatus.fromCode(code)).isEmpty();
        assertThat(BorrowerStatus.fromCode(code)).isEmpty();
        assertThat(PaymentStatus.fromCode(code)).isEmpty();
        assertThat(PropertyType.fromCode(code)).isEmpty();
    }

    @Test
    void paymentTypeFilterAcceptsCodeOrDisplayName() {
        assertThat(PaymentType.fromCodeOrDisplayName("reg")).contains(PaymentType.REGULAR);
        assertThat(PaymentType.fromCodeOrDisplayName(" Regular ")).contains(PaymentType.REGULAR);
        assertThat(PaymentType.fromCodeOrDisplayName("PREPAYMENT")).contains(PaymentType.PREPAYMENT);
        assertThat(PaymentType.fromCodeOrDisplayName("Refund")).isEmpty();
        assertThat(PaymentType.fromCodeOrDisplayName(" ")).isEmpty();
    }
}
