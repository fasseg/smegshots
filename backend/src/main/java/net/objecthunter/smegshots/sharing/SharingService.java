package net.objecthunter.smegshots.sharing;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import net.objecthunter.smegshots.asset.AssetDto;
import net.objecthunter.smegshots.asset.AssetRepository;
import net.objecthunter.smegshots.common.Cursor;
import net.objecthunter.smegshots.common.PageDto;
import net.objecthunter.smegshots.common.Timestamps;
import net.objecthunter.smegshots.error.BadRequestException;
import net.objecthunter.smegshots.error.NotFoundException;
import net.objecthunter.smegshots.user.User;
import net.objecthunter.smegshots.user.UserRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Owners grant and revoke partners; partners pick the timeline merge or leave. */
@Service
public class SharingService {

    private static final UUID MIN_UUID = new UUID(0L, 0L);

    private final PartnerShareRepository shares;
    private final UserRepository users;
    private final AssetRepository assets;
    private final AccessPolicy accessPolicy;
    private final Clock clock;

    public SharingService(
            final PartnerShareRepository shares,
            final UserRepository users,
            final AssetRepository assets,
            final AccessPolicy accessPolicy,
            final Clock clock) {
        this.shares = shares;
        this.users = users;
        this.assets = assets;
        this.accessPolicy = accessPolicy;
        this.clock = clock;
    }

    /** Result of a grant; {@code created} is false when the share already existed. */
    public record Grant(OutgoingShareDto share, boolean created) {
    }

    /** Every user but the caller, by username: candidates for sharing. */
    @Transactional(readOnly = true)
    public List<UserSummaryDto> directory(final UUID viewer) {
        return users.findAllByOrderByUsernameAsc().stream()
                .filter(user -> !user.getId().equals(viewer))
                .map(UserSummaryDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<OutgoingShareDto> outgoing(final UUID ownerId) {
        final List<PartnerShare> list = shares.findAllByKeyOwnerId(ownerId);
        final Map<UUID, User> partners = usersById(list.stream().map(PartnerShare::getPartnerId).collect(Collectors.toSet()));
        return list.stream()
                .filter(share -> partners.containsKey(share.getPartnerId()))
                .map(share -> new OutgoingShareDto(UserSummaryDto.from(partners.get(share.getPartnerId())), share.getCreatedAt()))
                .sorted(Comparator.comparing((final OutgoingShareDto dto) -> dto.partner().username()))
                .toList();
    }

    @Transactional
    public Grant grant(final UUID ownerId, final UUID partnerId) {
        if (ownerId.equals(partnerId)) {
            throw new BadRequestException("You cannot share with yourself");
        }
        final User partner = users.findById(partnerId).orElseThrow(() -> new NotFoundException("User not found"));
        final Optional<PartnerShare> existing = shares.findById(new PartnerShare.Key(ownerId, partnerId));
        if (existing.isPresent()) {
            return new Grant(new OutgoingShareDto(UserSummaryDto.from(partner), existing.get().getCreatedAt()), false);
        }
        final PartnerShare share = shares.save(new PartnerShare(ownerId, partnerId, Timestamps.now(clock)));
        return new Grant(new OutgoingShareDto(UserSummaryDto.from(partner), share.getCreatedAt()), true);
    }

    /** Idempotent. */
    @Transactional
    public void revoke(final UUID ownerId, final UUID partnerId) {
        shares.findById(new PartnerShare.Key(ownerId, partnerId)).ifPresent(shares::delete);
    }

    @Transactional(readOnly = true)
    public List<IncomingShareDto> incoming(final UUID partnerId) {
        final List<PartnerShare> list = shares.findAllByKeyPartnerId(partnerId);
        final Map<UUID, User> owners = usersById(list.stream().map(PartnerShare::getOwnerId).collect(Collectors.toSet()));
        return list.stream()
                .filter(share -> owners.containsKey(share.getOwnerId()))
                .map(share -> incomingDto(share, owners.get(share.getOwnerId())))
                .sorted(Comparator.comparing((final IncomingShareDto dto) -> dto.owner().username()))
                .toList();
    }

    @Transactional
    public IncomingShareDto setShowInTimeline(final UUID partnerId, final UUID ownerId, final boolean showInTimeline) {
        final PartnerShare share = shares.findById(new PartnerShare.Key(ownerId, partnerId))
                .orElseThrow(() -> new NotFoundException("Not shared with you"));
        if (share.isShowInTimeline() != showInTimeline) {
            share.setShowInTimeline(showInTimeline, Timestamps.now(clock));
        }
        final User owner = users.findById(ownerId).orElseThrow(() -> new NotFoundException("User not found"));
        return incomingDto(share, owner);
    }

    /** The partner stops receiving an owner's library. Idempotent. */
    @Transactional
    public void leave(final UUID partnerId, final UUID ownerId) {
        revoke(ownerId, partnerId);
    }

    /**
     * Change feed of one owner's library for a partner, oldest change first. Rows the partner may not see come as
     * {@code removed}; a first download (no cursor) leaves them out. {@code nextCursor} is the position after the last
     * row of the page and only null when the page is empty, so clients keep their last non-null cursor.
     */
    @Transactional(readOnly = true)
    public PageDto<PartnerChangeDto> partnerChanges(final UUID viewer, final UUID ownerId, final String cursor, final int limit) {
        accessPolicy.requireShare(ownerId, viewer);
        final Cursor since = cursor == null ? new Cursor(Instant.EPOCH, MIN_UUID) : Cursor.decode(cursor);
        final List<AssetRepository.PartnerChange> rows =
                assets.partnerChangesAfter(ownerId, since.timestamp(), since.id(), Pageable.ofSize(limit));
        final Map<UUID, String> names = accessPolicy.ownerNames(Set.of(ownerId));
        final Function<AssetRepository.PartnerChange, PartnerChangeDto> toDto = row -> row.visible()
                ? new PartnerChangeDto(row.asset().getId(), false, AssetDto.forViewer(row.asset(), viewer, names))
                : new PartnerChangeDto(row.asset().getId(), true, null);
        final List<PartnerChangeDto> items = rows.stream()
                .filter(row -> cursor != null || row.visible())
                .map(toDto)
                .toList();
        final String next = rows.isEmpty()
                ? null
                : new Cursor(rows.getLast().asset().getUpdatedAt(), rows.getLast().asset().getId()).encode();
        return new PageDto<>(items, next);
    }

    private IncomingShareDto incomingDto(final PartnerShare share, final User owner) {
        return new IncomingShareDto(UserSummaryDto.from(owner), share.isShowInTimeline(), share.getCreatedAt());
    }

    private Map<UUID, User> usersById(final Set<UUID> ids) {
        return users.findAllById(ids).stream().collect(Collectors.toUnmodifiableMap(User::getId, Function.identity()));
    }
}
