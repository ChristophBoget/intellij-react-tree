import Button from "./Button";
import { Button as Btn } from "./Button";
import { Fancy, Field } from "./Wrapped";
import { A } from "./Cycle";
import * as Ui from "./Ui";
import { LibButton } from "ui-lib";

export function App() {
  return (
    <div>
      <Button label="one" />
      <Btn label="two" onClick={() => {}} />
      <Fancy />
      <Field />
      <A />
      <Missing />
      <Ui.Panel />
      <LibButton />
    </div>
  );
}
