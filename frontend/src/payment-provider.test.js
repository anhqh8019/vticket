import {test} from 'node:test';
import assert from 'node:assert/strict';
import {transferProvider,isBankTransfer} from './payment-provider.js';
test('new orders prefer enabled VietinBank, while existing orders retain their provider',()=>{
 const config={vietinbankEnabled:true,vietqrEnabled:true};
 assert.equal(transferProvider({},config).provider,'vietinbank');
 assert.equal(transferProvider({paymentMethod:'VIETQR'},config).provider,'vietqr');
 assert.equal(transferProvider({paymentMethod:'VIETINBANK'},config).provider,'vietinbank');
 assert.equal(transferProvider({},{vietqrEnabled:true}).provider,'vietqr');
 assert.equal(transferProvider({paymentMethod:'VIETINBANK'},{vietqrEnabled:true}).enabled,false);
});
test('cash controls exclude both bank transfer selections',()=>{
 assert.equal(isBankTransfer('VIETINBANK'),true);assert.equal(isBankTransfer('VIETQR'),true);
 assert.equal(isBankTransfer(null),false);assert.equal(isBankTransfer('CASH'),false);
});
