package net.objecthunter.smegshots.sharing;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** The owner lets the partner see their library read-only; the partner decides whether it joins their timeline. */
@Entity
@Table(name = "partner_shares")
public class PartnerShare {

    @EmbeddedId
    private Key key;

    @Column(name = "show_in_timeline", nullable = false)
    private boolean showInTimeline;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PartnerShare() {
    }

    public PartnerShare(final UUID ownerId, final UUID partnerId, final Instant createdAt) {
        this.key = new Key(ownerId, partnerId);
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    public void setShowInTimeline(final boolean value, final Instant now) {
        this.showInTimeline = value;
        this.updatedAt = now;
    }

    public Key getKey() {
        return key;
    }

    public UUID getOwnerId() {
        return key.getOwnerId();
    }

    public UUID getPartnerId() {
        return key.getPartnerId();
    }

    public boolean isShowInTimeline() {
        return showInTimeline;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    @Embeddable
    public static class Key implements Serializable {

        @Column(name = "owner_id", nullable = false)
        private UUID ownerId;

        @Column(name = "partner_id", nullable = false)
        private UUID partnerId;

        protected Key() {
        }

        public Key(final UUID ownerId, final UUID partnerId) {
            this.ownerId = ownerId;
            this.partnerId = partnerId;
        }

        public UUID getOwnerId() {
            return ownerId;
        }

        public UUID getPartnerId() {
            return partnerId;
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof Key that && ownerId.equals(that.ownerId) && partnerId.equals(that.partnerId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(ownerId, partnerId);
        }
    }
}
