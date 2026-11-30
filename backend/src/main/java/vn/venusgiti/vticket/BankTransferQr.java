package vn.venusgiti.vticket;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** NAPAS account-transfer QR (EMV merchant-presented, CRC-16/CCITT-FALSE). No network calls. */
final class BankTransferQr {
 private BankTransferQr(){}
 static String generate(String bankBin,String account,BigDecimal amount,String reference){
  if(bankBin==null||!bankBin.matches("[0-9]{6}")||account==null||!account.matches("[0-9]{1,19}")
    ||amount==null||amount.signum()<=0||amount.stripTrailingZeros().scale()>0||amount.precision()-amount.scale()>13
    ||reference==null||!reference.matches("[A-Z0-9]{1,25}"))throw new IllegalArgumentException("Invalid bank transfer QR fields");
  String beneficiary=tlv("00",bankBin)+tlv("01",account);
  String merchant=tlv("00","A000000727")+tlv("01",beneficiary)+tlv("02","QRIBFTTA");
  String payload=tlv("00","01")+tlv("01","12")+tlv("38",merchant)+tlv("53","704")
    +tlv("54",amount.toBigIntegerExact().toString())+tlv("58","VN")+tlv("62",tlv("08",reference))+"6304";
  return payload+String.format(Locale.ROOT,"%04X",crc(payload));
 }
 private static String tlv(String tag,String value){int length=value.getBytes(StandardCharsets.UTF_8).length;if(length>99)throw new IllegalArgumentException("QR field too long");return tag+String.format(Locale.ROOT,"%02d",length)+value;}
 static int crc(String data){int value=0xFFFF;for(byte item:data.getBytes(StandardCharsets.UTF_8)){value^=(item&255)<<8;for(int i=0;i<8;i++)value=(value&0x8000)!=0?((value<<1)^0x1021)&0xFFFF:(value<<1)&0xFFFF;}return value;}
}
