import { Icon } from "./Icon";

export function Button({ label, onClick }: { label: string; onClick?: () => void }) {
  return (
    <button onClick={onClick}>
      <Icon glyph="star" />
      {label}
    </button>
  );
}

export default Button;
