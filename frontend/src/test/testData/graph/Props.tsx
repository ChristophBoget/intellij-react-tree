import React, { PureComponent } from "react";

interface CardProps {
  title: string;
  subtitle?: string;
  children?: React.ReactNode;
}

export function Card(props: CardProps) {
  return <section>{props.title}</section>;
}

type BadgeProps = { count: number } & { tone: string };

export const Badge = (props: BadgeProps) => <span>{props.count}</span>;

export function Spread({ id, label: text, ...rest }: { id: string; label: string; extra?: number }) {
  return <div id={id}>{text}</div>;
}

export class Counter extends React.Component<{ start: number; step?: number }> {
  render() {
    return <div />;
  }
}

export class Pure extends PureComponent<CardProps> {
  render() {
    return <div />;
  }
}

export function Untyped(props) {
  return <div>{props.anything}</div>;
}

export function Dashboard() {
  return (
    <main>
      <Card title="a" />
      <Card title="b" subtitle="c" />
      <Badge count={1} tone="info" />
      <Spread id="x" label="y" />
      <Counter start={0} />
      <Pure title="p" />
      <Untyped anything={1} />
    </main>
  );
}
