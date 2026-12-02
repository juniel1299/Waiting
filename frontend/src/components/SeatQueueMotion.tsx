/**
 * 첫 화면 모션 그래픽: 좌석 네 칸과 대기열 세 명. 두 번째 자리 사람이 일어나면 맨 앞 대기자가 그 자리로 가고 줄이 한 칸 당겨진다.
 * 서비스의 '대기 → 빈자리 → 확정'을 그림으로 보여 주는 장식(화면 읽기에서는 숨김). 동작 줄이기면 마지막 장면으로 멈춘다(globals.css).
 */
const SEATS = [150, 205, 260, 315];

export function SeatQueueMotion() {
  return (
    <svg className="seat-motion" viewBox="0 20 360 84" aria-hidden="true" focusable="false">
      <line className="floor" x1="12" y1="96" x2="348" y2="96" />
      {SEATS.map((x) => (
        <rect key={x} className="chair" x={x - 20} y="52" width="40" height="38" rx="9" />
      ))}
      <circle className="glow" cx={SEATS[1]} cy="70" r="26" />
      {/* 앉아 있는 사람들: 두 번째 자리 사람이 떠난다 */}
      <circle className="person" cx={SEATS[0]} cy="40" r="10" />
      <circle className="person leaver" cx={SEATS[1]} cy="40" r="10" />
      <circle className="person" cx={SEATS[2]} cy="40" r="10" />
      <circle className="person" cx={SEATS[3]} cy="40" r="10" />
      {/* 대기열(왼쪽, 오른쪽이 맨 앞): 맨 앞 사람은 빈자리로, 나머지는 한 칸 앞으로 */}
      <circle className="waiter front" cx="96" cy="40" r="10" style={{ ["--take-x" as string]: `${SEATS[1] - 96}px` }} />
      <circle className="waiter second" cx="66" cy="40" r="10" style={{ ["--step-x" as string]: "30px" }} />
      <circle className="waiter third" cx="36" cy="40" r="10" style={{ ["--step-x" as string]: "30px" }} />
    </svg>
  );
}
