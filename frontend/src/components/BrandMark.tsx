/** 다음자리 표시: 좌석 세 칸 중 마지막 한 칸이 '다음 자리'(호박색). 장식이라 화면 읽기에서는 숨긴다. */
export function BrandMark() {
  return (
    <svg className="brand-mark" viewBox="0 0 26 18" aria-hidden="true" focusable="false">
      <rect className="seat" x="0" y="4" width="7" height="10" rx="2" />
      <rect className="seat" x="9.5" y="4" width="7" height="10" rx="2" />
      <rect className="seat next" x="19" y="4" width="7" height="10" rx="2" />
      <rect className="seat" x="0" y="15" width="26" height="2" rx="1" opacity="0.35" />
    </svg>
  );
}
