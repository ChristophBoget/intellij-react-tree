import { Icon } from "./Icon";

export function Button(props: { label: string; onClick?: () => void }) {
  return (
    <button onClick={props.onClick}>
      <Icon glyph="star" />
      {props.label}
    </button>
  );
}

export default Button;
