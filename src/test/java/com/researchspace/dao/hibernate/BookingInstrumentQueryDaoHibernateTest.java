package com.researchspace.dao.hibernate;

import static org.assertj.core.api.Assertions.assertThat;

import com.researchspace.api.v1.model.ApiInstrument;
import com.researchspace.dao.BookingInstrumentQueryDao;
import com.researchspace.model.User;
import com.researchspace.model.inventory.Instrument;
import com.researchspace.testutils.SpringTransactionalTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

public class BookingInstrumentQueryDaoHibernateTest extends SpringTransactionalTest {

  @Autowired private BookingInstrumentQueryDao dao;

  @Test
  public void eligibleTargetsMatchOnlyCanonicalInstrumentGlobalIds() {
    User owner = createAndSaveRandomUser();
    initialiseContentWithEmptyContent(owner);
    ApiInstrument instrument = createBasicInstrumentForUser(owner, "Canonical id target");
    long id = instrument.getId();

    assertThat(dao.searchEligibleBookingTargets("IN" + id, 20, owner))
        .extracting(Instrument::getId)
        .containsExactly(id);
    assertThat(dao.searchEligibleBookingTargets("in" + id, 20, owner))
        .extracting(Instrument::getId)
        .containsExactly(id);
    assertThat(dao.searchEligibleBookingTargets("IN0" + id, 20, owner)).isEmpty();
    assertThat(dao.searchEligibleBookingTargets("IN0", 20, owner)).isEmpty();
    assertThat(dao.searchEligibleBookingTargets("IN" + Long.MAX_VALUE + "0", 20, owner)).isEmpty();
  }
}
