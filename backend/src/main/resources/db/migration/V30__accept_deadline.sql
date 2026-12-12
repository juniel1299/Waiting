-- 대기 확정 수락 기한: 대기에서 확정된 신청은 accept_by 까지 '참석할게요'를 눌러야 한다 (null 이면 기한 없음·이미 수락).
-- 기한이 지나면 예약 작업이 취소하고(CANCELLED_ACCEPT_EXPIRED) 다음 대기자를 확정한다.
alter table reservation add column accept_by timestamptz;
create index ix_reservation_accept_by on reservation (accept_by) where accept_by is not null;

alter table reservation_history drop constraint reservation_history_reason_check;
alter table reservation_history add constraint reservation_history_reason_check check (reason in (
    'RESERVED', 'WAITLISTED', 'CANCELLED_BY_SELF', 'PROMOTED_AFTER_CANCEL', 'PROMOTED_BY_CAPACITY',
    'CANCELLED_BY_WITHDRAWAL', 'PROMOTED_AFTER_WITHDRAWAL', 'CANCELLED_ACCEPT_EXPIRED'));
