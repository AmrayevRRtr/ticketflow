package com.ticketflow.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ticketflow.catalog.domain.Show;
import com.ticketflow.common.error.NotFoundException;
import com.ticketflow.common.security.CurrentUser;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

@SpringJUnitConfig({CatalogConfiguration.class, CatalogService.class})
@MockitoBean(types = CatalogStore.class)
class CatalogShowCacheTest {

    private final CatalogService catalog;
    private final CatalogStore store;

    @Autowired
    CatalogShowCacheTest(CatalogService catalog, CatalogStore store) {
        this.catalog = catalog;
        this.store = store;
    }

    @Test
    void repeatedDetailRequestsCallTheStoreOnce() {
        Show show = draft();
        when(store.findShow(show.id())).thenReturn(Optional.of(show));

        assertThat(catalog.get(show.id())).isEqualTo(show);
        assertThat(catalog.get(show.id())).isEqualTo(show);

        verify(store).findShow(show.id());
    }

    @Test
    void updateEvictsTheOldShow() {
        Show show = draft();
        Show updated = show.update("Matinee", show.city(), show.startsAt());
        when(store.findShow(show.id())).thenReturn(Optional.of(show), Optional.of(updated));
        when(store.lockShow(show.id())).thenReturn(Optional.of(show));
        when(store.saveShow(any(Show.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(catalog.get(show.id())).isEqualTo(show);
        assertThat(catalog.update(show.id(), updated.title(), updated.city(), updated.startsAt(), admin()))
                .isEqualTo(updated);
        assertThat(catalog.get(show.id())).isEqualTo(updated);

        verify(store, times(2)).findShow(show.id());
    }

    @Test
    void publishingEvictsTheDraft() {
        Show show = draft();
        Show published = show.publish(true, Instant.now());
        when(store.findShow(show.id())).thenReturn(Optional.of(show), Optional.of(published));
        when(store.lockShow(show.id())).thenReturn(Optional.of(show));
        when(store.hasSeats(show.id())).thenReturn(true);
        when(store.saveShow(any(Show.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(catalog.get(show.id())).isEqualTo(show);
        assertThat(catalog.publish(show.id(), admin())).isEqualTo(published);
        assertThat(catalog.get(show.id())).isEqualTo(published);

        verify(store, times(2)).findShow(show.id());
    }

    @Test
    void deletingEvictsTheRemovedShow() {
        Show show = draft();
        when(store.findShow(show.id())).thenReturn(Optional.of(show), Optional.empty());
        when(store.lockShow(show.id())).thenReturn(Optional.of(show));

        assertThat(catalog.get(show.id())).isEqualTo(show);
        catalog.delete(show.id(), admin());

        assertThatThrownBy(() -> catalog.get(show.id())).isInstanceOf(NotFoundException.class);
        verify(store, times(2)).findShow(show.id());
    }

    private static Show draft() {
        return Show.draft(UUID.randomUUID(), "Evening set", "Almaty", Instant.now().plusSeconds(3600));
    }

    private static CurrentUser admin() {
        CurrentUser user = mock(CurrentUser.class);
        when(user.hasRole("ADMIN")).thenReturn(true);
        return user;
    }
}
