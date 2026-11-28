-- checks.sql 이 위반을 실제로 잡는지 확인한다. 한 트랜잭션에서 위반 데이터를 만들고 검사한 뒤 되돌린다.
-- 기대: ① 1행, ③ 3행(SELFTEST skip 1·SELFTEST history 2), ④ 2행(SELFTEST missed·SELFTEST history), ⑤ 1행, ⑥ 1행, ⑦ 1행.
-- ②는 DB unique 인덱스(ux_reservation_active)가 막아 만들 수 없다.
begin;
insert into account (login_id, password_hash, display_name, role, created_at)
values ('selftest_a', '!x', 'a', 'PARTICIPANT', now()), ('selftest_b', '!x', 'b', 'PARTICIPANT', now()),
       ('selftest_c', '!x', 'c', 'PARTICIPANT', now());
insert into study_session (title, starts_at, location, capacity, created_at)
values ('SELFTEST over', now() + interval '1 day', 'x', 1, now()),
       ('SELFTEST skip', now() + interval '1 day', 'x', 2, now()),
       ('SELFTEST missed', now() + interval '1 day', 'x', 2, now());
-- ① 정원 1 에 확정 2
insert into reservation (study_session_id, account_id, status, created_at)
select s.id, a.id, 'CONFIRMED', now() from study_session s, account a
where s.title = 'SELFTEST over' and a.login_id in ('selftest_a', 'selftest_b');
-- ③ 먼저 온 대기(b)가 남았는데 늦게 온 c 가 확정 (정원 2, 확정 a·c)
insert into reservation (study_session_id, account_id, status, created_at)
select s.id, a.id, case a.login_id when 'selftest_b' then 'WAITING' else 'CONFIRMED' end, now()
from study_session s, account a where s.title = 'SELFTEST skip' and a.login_id like 'selftest_%' order by a.login_id;
-- ④ 정원 2 에 확정 1, 대기 1
insert into reservation (study_session_id, account_id, status, created_at)
select s.id, a.id, case a.login_id when 'selftest_a' then 'CONFIRMED' else 'WAITING' end, now()
from study_session s, account a where s.title = 'SELFTEST missed' and a.login_id in ('selftest_a', 'selftest_b');
-- ⑤⑥⑦ 예약 변경 이력(V22): a 가 먼저 대기했는데(남아 있음) 나중에 대기한 b 가 승격, c 는 대기자가 있는데 직접 확정,
-- c 의 마지막 이력은 취소인데 현재는 확정. (신청 id 는 a < b < c)
insert into study_session (title, starts_at, location, capacity, created_at)
values ('SELFTEST history', now() + interval '1 day', 'x', 5, now());
insert into reservation (study_session_id, account_id, status, created_at)
select s.id, a.id, case a.login_id when 'selftest_a' then 'WAITING' else 'CONFIRMED' end, now()
from study_session s, account a where s.title = 'SELFTEST history' and a.login_id like 'selftest_%' order by a.login_id;
insert into reservation_history (reservation_id, from_status, to_status, reason, occurred_at)
select r.id, null, 'WAITING', 'WAITLISTED', now() from reservation r join account a on a.id = r.account_id
join study_session s on s.id = r.study_session_id where s.title = 'SELFTEST history' and a.login_id = 'selftest_a';
insert into reservation_history (reservation_id, from_status, to_status, reason, occurred_at)
select r.id, f, t, reason, now()
from reservation r join account a on a.id = r.account_id join study_session s on s.id = r.study_session_id,
     (values (1, null, 'WAITING', 'WAITLISTED'), (2, 'WAITING', 'CONFIRMED', 'PROMOTED_AFTER_CANCEL')) v(n, f, t, reason)
where s.title = 'SELFTEST history' and a.login_id = 'selftest_b' order by v.n;
insert into reservation_history (reservation_id, from_status, to_status, reason, occurred_at)
select r.id, f, t, reason, now()
from reservation r join account a on a.id = r.account_id join study_session s on s.id = r.study_session_id,
     (values (1, null, 'CONFIRMED', 'RESERVED'), (2, 'CONFIRMED', 'CANCELLED', 'CANCELLED_BY_SELF')) v(n, f, t, reason)
where s.title = 'SELFTEST history' and a.login_id = 'selftest_c' order by v.n;
\i loadtest/checks.sql
rollback;
