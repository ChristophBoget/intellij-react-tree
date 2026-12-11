import { memo, forwardRef } from "react";
import { Icon } from "./Icon";

export const Fancy = memo(function FancyInner() {
  return <Icon glyph="fancy" />;
});

export const Field = forwardRef<HTMLInputElement, {}>((props, ref) => <input ref={ref} />);
