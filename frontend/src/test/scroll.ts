import { vi } from 'vitest';

/** Fakes a scrollable window in jsdom: content height, current scroll offset and a scrollTo spy. */
export function stubWindowScroll(contentHeight: number) {
  Object.defineProperty(document.documentElement, 'scrollHeight', { configurable: true, value: contentHeight });
  const scrollTo = vi.spyOn(window, 'scrollTo').mockImplementation(() => undefined);
  const scrollIntoView = vi.fn();
  Object.defineProperty(Element.prototype, 'scrollIntoView', { configurable: true, writable: true, value: scrollIntoView });
  const setScrollY = (y: number) => Object.defineProperty(window, 'scrollY', { configurable: true, value: y });
  const restore = () => {
    Reflect.deleteProperty(document.documentElement, 'scrollHeight');
    Reflect.deleteProperty(Element.prototype, 'scrollIntoView');
    setScrollY(0);
  };
  return { scrollTo, scrollIntoView, setScrollY, restore };
}
