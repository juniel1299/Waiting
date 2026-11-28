-- 예약 변경 이력: 신청(reservation) 상태가 실제로 바뀔 때마다 한 줄. 상태 변경과 같은 트랜잭션에서 쓴다.
-- from_status 가 null 이면 신청 생성(직접 예약 확정·대기 신청). 이 표가 생기기 전에 만든 신청은 생성 행이 없다
-- (과거 변경 시각·사유를 지어내지 않는다: 화면은 reservation.created_at·cancelled_at 만 '기록 시작 전'으로 보여 준다).
create table reservation_history (
    id               bigserial primary key,
    -- 회차 삭제 → 신청 삭제(V8 cascade) → 이력도 같은 문장에서 물리 삭제
    reservation_id   bigint      not null references reservation (id) on delete cascade,
    from_status      varchar(20),
    to_status        varchar(20) not null,
    reason           varchar(40) not null,
    -- 처리한 계정(본인·취소한 사람·정원을 바꾼 관리자·탈퇴 처리자). 내부 기록이며 화면·API 로 내보내지 않는다.
    -- 계정은 탈퇴해도 행이 익명화되어 남지만(V5), 데모 계정 정리처럼 행이 지워지면 null 로 둔다.
    actor_account_id bigint references account (id) on delete set null,
    -- 요청이 시작된 시각(신청의 created_at·cancelled_at 과 같은 값). 순서 판단은 id 로 한다
    occurred_at      timestamptz not null,
    constraint reservation_history_from_check check (from_status in ('CONFIRMED', 'WAITING', 'CANCELLED')),
    constraint reservation_history_to_check check (to_status in ('CONFIRMED', 'WAITING', 'CANCELLED')),
    constraint reservation_history_reason_check check (reason in (
        'RESERVED', 'WAITLISTED', 'CANCELLED_BY_SELF', 'PROMOTED_AFTER_CANCEL', 'PROMOTED_BY_CAPACITY',
        'CANCELLED_BY_WITHDRAWAL', 'PROMOTED_AFTER_WITHDRAWAL'))
);

-- 신청별 조회(내 신청·회차 관리의 '변경 이력'). 순서는 id(삽입 순서 = 회차 잠금 아래 처리 순서)
create index ix_reservation_history_reservation on reservation_history (reservation_id, id);
-- 처리자 FK: 계정 행 삭제(데모 정리) 때 set null 을 찾는 데 쓴다
create index ix_reservation_history_actor on reservation_history (actor_account_id) where actor_account_id is not null;
