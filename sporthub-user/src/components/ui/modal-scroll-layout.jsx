import * as React from 'react';
import './modal-scroll-layout.css';


function flatten(children) {
  return React.Children.toArray(children).flatMap((child) =>
    React.isValidElement(child) && child.type === React.Fragment
      ? flatten(child.props.children)
      : [child],
  );
}
export function ModalScrollLayout({ children, headerTypes, footerTypes }) {
  const header = [],
    body = [],
    footer = [],
    chrome = [];
  for (const child of flatten(children)) {
    if (React.isValidElement(child) && headerTypes.includes(child.type)) header.push(child);
    else if (React.isValidElement(child) && footerTypes.includes(child.type)) footer.push(child);
    else if (
      React.isValidElement(child) &&
      /(?:^|\s)absolute(?:\s|$)/.test(child.props.className || '')
    )
      chrome.push(child);
    else body.push(child);
  }
  return (
    <>
      {header.length === 1 ? header : <div data-slot="modal-scroll-heading">{header}</div>}
      <div data-slot="modal-scroll-body">{body}</div>
      {footer}
      {chrome}
    </>
  );
}
export function hasOwnScrollLayout(className = '') {
  return (
    /(?:^|\s)(?:[^\s:]+:)*overflow-hidden(?:\s|$)/.test(className) ||
    /(?:^|\s)(?:venue-dialog|aop-dialog|match-operations-dialog|op-publish-dialog|contract-crud-dialog)(?:\s|$)/.test(
      className,
    )
  );
}
