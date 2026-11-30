export function transferProvider(order, config) {
  const provider = order.paymentMethod === 'VIETQR' ? 'vietqr'
    : order.paymentMethod === 'VIETINBANK' || config.vietinbankEnabled ? 'vietinbank' : 'vietqr';
  return { provider, label: provider === 'vietinbank' ? 'VietinBank' : 'VietQR',
    enabled: !!(provider === 'vietinbank' ? config.vietinbankEnabled : config.vietqrEnabled) };
}
export function isBankTransfer(method) {
  return method === 'VIETQR' || method === 'VIETINBANK';
}
