-- 모임 회원 내보내기: 생성자가 내보낸 계정은 다시 허용될 때까지 그 모임에 가입할 수 없다.
create table club_ban (
    club_id    bigint      not null references club (id) on delete cascade,
    account_id bigint      not null references account (id) on delete cascade,
    banned_at  timestamptz not null,
    primary key (club_id, account_id)
);
