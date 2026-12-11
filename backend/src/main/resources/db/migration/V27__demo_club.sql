-- 데모 체험 모임: 체험마다 샘플 모임을 하나 만든다. 같은 체험의 계정에게만 보이고(일반 모임은 null), 체험을 정리할 때 함께 지운다.
alter table club add column demo_trial_id bigint references demo_trial (id) on delete cascade;
create index ix_club_demo_trial on club (demo_trial_id) where demo_trial_id is not null;
