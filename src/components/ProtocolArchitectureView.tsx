import React from 'react';
import { AppLocale } from '../lib/i18n';

interface ProtocolArchitectureViewProps {
  locale: AppLocale;
}

export const ProtocolArchitectureView: React.FC<ProtocolArchitectureViewProps> = ({ locale }) => {
  const isKa = locale === 'ka';

  const sections = [
    {
      index: '01.',
      title: isKa ? 'პირდაპირი Tesla Vehicle Command BLE პროტოკოლი' : 'Direct Tesla Vehicle Command BLE Protocol',
      body: isKa
        ? 'სკანირება ფილტრავს სახელებს ფორმატით "S" + SHA1(VIN)-ის პირველი 8 ბაიტი (16 hex სიმბოლო) + "C". GATT სერვისი 00000211-b2d1-43f0-9b88-960cebf8b91e იყენებს 00000212-ს ჩასაწერად და 00000213-ს ინდიკაციებისთვის. სრული .proto სქემები (vcsec, car_server, universal_message, signatures, keys), ECDH P-256 ჰენდშეიკი, კლიმატის/დამტენის ბრძანებები და HMAC-SHA256 ხელმოწერა მუშაობს პირდაპირ ავტომობილთან.'
        : 'Scanning matches "S" + first 8 bytes of SHA1(VIN) in lowercase hex + "C". GATT service 00000211-b2d1-43f0-9b88-960cebf8b91e writes to 00000212 and indicates on 00000213. Full protobuf schemas (vcsec, car_server, universal_message, signatures, keys), ECDH P-256 session handshake, climate/charging commands, and HMAC-SHA256 authentication run directly over Bluetooth LE.',
    },
    {
      index: '02.',
      title: isKa
        ? 'QR დაწყვილება (POST /api/pair/join) და ტელემეტრიის ატვირთვა'
        : 'QR Server Pairing (POST /api/pair/join) & Conflated Upload',
      body: isKa
        ? 'აპლიკაციაში არ არის Firebase, Google Sign-In ან რაიმე საიდუმლო გასაღები. CameraX + ML Kit ასკანერებს მანქანის ეკრანის QR კოდს (pair + k პარამეტრები) და უკავშირდება https://teslamedia.onrender.com/api/pair/join-ს. მიღებული ტოკენი იგზავნება X-Pair-Token და X-Pair-Code ჰედერებით POST /api/pair/vehicle-ზე (მეტრიკული ერთეულები: კმ, ბარი, °C), ექსპონენციური დაყოვნებითა და 401-ზე მყისიერი შეჩერებით.'
        : 'The Android app contains zero Firebase SDKs, zero Google Sign-In, and zero embedded secrets. CameraX + ML Kit scans the car screen QR (pair + hex key k) and joins via POST https://teslamedia.onrender.com/api/pair/join. Conflated metric telemetry (km, bar, °C, nullable fields) uploads to POST /api/pair/vehicle with X-Pair-Token and X-Pair-Code headers, exponential backoff up to 5 min, and immediate stop on HTTP 401.',
    },
    {
      index: '03.',
      title: isKa
        ? 'Android Keystore StrongBox, ბიომეტრია და EncryptedSharedPreferences'
        : 'Android Keystore StrongBox, Biometrics & EncryptedSharedPreferences',
      body: isKa
        ? 'EC P-256 პირადი გასაღები გენერირდება Android Keystore-ში (StrongBox მხარდაჭერით), ხოლო გაღებისა და საბარგულის ბრძანებები მოითხოვს BiometricPrompt დადასტურებას. დაწყვილების კოდი, ტოკენი და deviceId ინახება მხოლოდ EncryptedSharedPreferences-ში, არასოდეს ილოგება და იშლება Disconnect/Wipe-ზე.'
        : 'The EC P-256 private key lives in Android Keystore (StrongBox when supported). Unlock and trunk actions support BiometricPrompt verification. The pairing code, server token, and stable deviceId live exclusively in EncryptedSharedPreferences, are never logged, and are cleared cleanly on Disconnect or Wipe.',
    },
    {
      index: '04.',
      title: isKa ? 'არაოფიციალური აპი და OBD-II გამორიცხვა' : 'Unofficial App & ELM327 OBD-II Exclusion',
      body: isKa
        ? 'არაოფიციალური აპლიკაცია. არ არის აფილირებული, დამტკიცებული ან დაფინანსებული Tesla, Inc.-ის მიერ. Tesla-ს ავტომობილებზე სტანდარტული ELM327 OBD-II ადაპტერები არ მუშაობს, ამიტომ მთელი ტელემეტრია და მართვა ეფუძნება პირდაპირ BLE კავშირს.'
        : 'Unofficial app. Not affiliated with, endorsed by or sponsored by Tesla, Inc. Standard ELM327 OBD-II adapters do not expose Tesla telemetry, so all vehicle control and telemetry rely directly on Tesla BLE Vehicle Command.',
    },
  ];

  return (
    <div className="grid grid-cols-1 md:grid-cols-2 gap-6">
      {sections.map((sec) => (
        <article
          key={sec.index}
          className="rounded-2xl border border-zinc-800 bg-[#111114] p-6 space-y-3"
        >
          <h3 className="text-base font-semibold text-zinc-100">
            {sec.index} {sec.title}
          </h3>
          <p className="text-sm text-zinc-400 leading-relaxed">{sec.body}</p>
        </article>
      ))}
    </div>
  );
};
