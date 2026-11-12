export function log(message: string): void {
  console.log(`${new Date().toLocaleTimeString()}  ${message}`);
}

export function warn(message: string): void {
  console.warn(`${new Date().toLocaleTimeString()}  ${message}`);
}
