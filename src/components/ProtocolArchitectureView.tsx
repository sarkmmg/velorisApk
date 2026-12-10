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
        ? 'მუდმივი Firebase RTDB (/teslamedia/{userKey}) და VIN იზოლაცია'
        : 'Permanent Firebase RTDB (/teslamedia/{userKey}) & VIN Isolation',
      body: isKa
        ? 'ყველა დროებითი დაწყვილების კოდი ამოღებულია. ავტორიზაციის შემდეგ Gmail-ის სახელი ხდება მუდმივი userKey (/teslamedia/sarkmmg), ხოლო სტუმრები იყენებენ /teslamedia/guest_{deviceId}-ს. თითოეული ავტომობილი იზოლირებულია /vehicles/{VIN}/telemetry, /settings (model, paintColor, tpmsMinBar) და /commands კვანძებში.'
        : 'All random temporary pairing codes are removed. Signed-in users receive a permanent Gmail-derived namespace (/teslamedia/{userKey}) while guests use /teslamedia/guest_{deviceId}. Each vehicle is isolated under /vehicles/{VIN}/telemetry, /settings (model, paintColor, per-VIN tpmsMinBar), and /commands.',
    },
    {
      index: '03.',
      title: isKa
        ? 'სანდო მოწყობილობები, ერთჯერადი 4-ნიშნა PIN + QR ბმული და StrongBox'
        : 'Trusted Devices, One-Time 4-Digit PIN + Direct QR Link & StrongBox',
      body: isKa
        ? 'ახალი მოწყობილობის დასაკავშირებლად გენერირდება 5-წუთიანი ერთჯერადი 4-ნიშნა PIN (/teslamedia/_pairingPins/{pin}) და პირდაპირი ?pairPin={pin} QR ბმული. დაკავშირების შემდეგ მოწყობილობა მუდმივად ინახება /devices/{deviceId}-ში, ხოლო EC P-256 BLE გასაღები დაცულია Android Keystore StrongBox-ით.'
        : 'Linking a new car browser or phone generates a 5-minute one-time 4-digit PIN (/teslamedia/_pairingPins/{pin}) and a scannable ?pairPin={pin} QR code. Once linked, the device is trusted permanently under /devices/{deviceId} until disconnected in Settings, while the EC P-256 BLE key lives in Android Keystore StrongBox.',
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
