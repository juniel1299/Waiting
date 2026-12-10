-- 모임 회차: 모임 운영자가 연 회차. 모임 회원만 예약·대기 신청한다. 모임을 지우면 모임 회차(와 그 신청)도 지워진다.
alter table study_session add column club_id bigint references club (id) on delete cascade;
create index ix_study_session_club on study_session (club_id, starts_at) where club_id is not null;
