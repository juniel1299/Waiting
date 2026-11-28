-- 부하 실행 뒤 정합성 검증. 모든 쿼리가 0행이어야 정상이다.
-- 시작 전 회차만 본다(시작된 회차는 예약·취소가 막혀 대기가 남는 것이 정상).

\echo '① 정원 초과: 회차별 CONFIRMED 수 > capacity'
select s.id as session_id, s.capacity, count(*) as confirmed
from study_session s
join reservation r on r.study_session_id = s.id and r.status = 'CONFIRMED'
group by s.id, s.capacity
having count(*) > s.capacity;

\echo '② 활성 신청 중복: 같은 (회차, 계정)에 CANCELLED 가 아닌 신청 2건 이상'
select study_session_id, account_id, count(*) as active
from reservation
where status <> 'CANCELLED'
group by study_session_id, account_id
having count(*) > 1;

\echo '③ 대기 추월: 아직 WAITING 인 신청보다 늦은 id 의 신청이 CONFIRMED'
-- id 순서 = 신청 순서(V3 주석). 대기자가 있으면 신규 예약은 막히고 승격은 id 순이므로,
-- 남은 대기자보다 늦게 들어온 확정은 "대기를 건너뛴 직접 확정" 또는 "순서를 어긴 승격" 이다.
-- 순서대로 승격된 대기자는 남은 대기자보다 id 가 작아 걸리지 않는다.
select c.study_session_id as session_id, c.id as confirmed_id, min(w.id) as earlier_waiting_id
from reservation c
join reservation w on w.study_session_id = c.study_session_id and w.status = 'WAITING' and w.id < c.id
join study_session s on s.id = c.study_session_id and s.starts_at > now()
where c.status = 'CONFIRMED'
group by c.study_session_id, c.id;

\echo '④ 승격 누락: 빈자리가 있는데 WAITING 이 남은 회차'
select s.id as session_id, s.capacity,
       count(*) filter (where r.status = 'CONFIRMED') as confirmed,
       count(*) filter (where r.status = 'WAITING') as waiting
from study_session s
join reservation r on r.study_session_id = s.id
where s.starts_at > now()
group by s.id, s.capacity
having count(*) filter (where r.status = 'WAITING') > 0
   and count(*) filter (where r.status = 'CONFIRMED') < s.capacity;

-- 예약 변경 이력(V22) 이후 신청만 대상. 이력은 회차 행 잠금 아래에서 쓰이므로 id 순서 = 처리 순서다(occurred_at 아님).

\echo '⑤ 이력과 현재 상태 불일치: 이력이 있는 신청의 마지막 이력 상태 <> 현재 상태'
select r.id as reservation_id, r.status, last.to_status as last_history_status
from reservation r
join lateral (select to_status from reservation_history h where h.reservation_id = r.id order by h.id desc limit 1) last on true
where last.to_status <> r.status;

\echo '⑥ 승격 순서 위반: 대기 중이던 신청보다 늦게 대기한 신청이 먼저 승격'
select a.reservation_id as promoted_first, b.reservation_id as waited_earlier
from reservation_history a
join reservation ra on ra.id = a.reservation_id
join reservation_history bw on bw.reason = 'WAITLISTED' and bw.id < a.id
join reservation rb on rb.id = bw.reservation_id and rb.study_session_id = ra.study_session_id and rb.id < ra.id
join reservation_history b on b.reservation_id = rb.id
where a.reason like 'PROMOTED%'
  and not exists (select 1 from reservation_history e where e.reservation_id = rb.id and e.from_status = 'WAITING' and e.id < a.id)
group by a.reservation_id, b.reservation_id;

\echo '⑦ 대기를 건너뛴 직접 확정: 대기자가 남아 있는 동안 기록된 직접 예약 확정(RESERVED)'
-- ③ 은 "대기를 건너뛴 직접 확정"과 "늦은 승격"을 구분하지 못했다. 이력은 사유가 있으므로 직접 확정만 골라 본다.
select r.reservation_id as reserved_id, w.reservation_id as waiting_id
from reservation_history r
join reservation rr on rr.id = r.reservation_id
join reservation_history w on w.reason = 'WAITLISTED' and w.id < r.id
join reservation rw on rw.id = w.reservation_id and rw.study_session_id = rr.study_session_id
where r.reason = 'RESERVED'
  and not exists (select 1 from reservation_history e where e.reservation_id = w.reservation_id and e.from_status = 'WAITING' and e.id < r.id);
