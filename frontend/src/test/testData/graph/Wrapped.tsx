import { memo, forwardRef } from "react";
import { Icon } from "./Icon";

export const Fancy = memo(function FancyInner({ tone }: { tone?: string }) {
  return <Icon glyph="fancy" />;
});

interface FieldProps {
  value: string;
  placeholder?: string;
}

export const Field = forwardRef<HTMLInputElement, FieldProps>((props: FieldProps, ref) => <input ref={ref} />);
