import * as SelectPrimitive from "@radix-ui/react-select";
import { IconChevronDown } from "icon-lib";
import { createContext } from "react";

const CalloutContext = createContext(null);
const SelectGroup = SelectPrimitive.Group;

export function Select({ icon: Icon }: { icon: any }) {
  return (
    <CalloutContext.Provider value={null}>
      <SelectPrimitive.Portal />
      <SelectPrimitive.ItemText />
      <SelectGroup />
      <IconChevronDown />
      <Icon />
    </CalloutContext.Provider>
  );
}
