-- 출석 체크: 시작한 회차의 확정 신청에 회차 관리자가 출석·결석을 표시한다 (없으면 아직 표시 안 함).
alter table reservation add column attendance varchar(10) check (attendance in ('PRESENT', 'ABSENT'));
