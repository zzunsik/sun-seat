#!/usr/bin/env bash
# 추적하는 파일에 식별 정보로 보이는 값이 있는지 찾는다(#290, AGENTS.md "공개 저장소에서 지킬 것").
# 공개해도 되는 패턴만 여기에 둔다. 실명처럼 목록 자체가 비밀인 금지어는 pre-push 훅(scripts/git-hooks/pre-push)이 본다.
#
# 사용법: scripts/pii-scan.sh [저장소 폴더, 기본은 현재 저장소]
#
# 찾는 것
#   - 로컬 사용자 경로: macOS·Linux·Windows의 홈 폴더. `...`, `<이름>` 같은 자리표시와 CI의 runner는 뺀다.
#   - 사설 IP: 10/8, 172.16/12, 192.168/16, 100.64/10. 에뮬레이터 공용 주소 10.0.2.x는 뺀다.
#   - adb 시리얼 형태: 삼성 시리얼(R + 숫자 + 9자), 무선 디버깅 이름(adb-…-…), `adb -s`·`ANDROID_SERIAL=` 뒤의 실제 값
#   - 이메일: noreply 주소, 예시용 도메인(example.*, .invalid, .test, .example), git@github.com은 뺀다.
#   - 소수점 셋째 자리 이상인 국내 좌표(위도 33~38, 경도 124~131). 끝의 0은 자릿수로 세지 않는다.
#     공개 장소나 지어낸 값이면 scripts/pii-scan-allow.txt에 값과 근거를 적는다.
#
# 파일 내용과 이름, 심볼릭 링크가 가리키는 경로를 본다. 바이너리(BOM 없는 UTF-16 포함)는 내용을 보지 않는다.
# 찾은 값은 출력하지 않는다. CI 로그도 공개되므로 `파일:줄`만 찍는다.
# 종료 코드: 0 없음, 1 찾음, 2 사용법·실행 오류
set -euo pipefail

[ $# -le 1 ] || { echo "사용법: $0 [저장소 폴더]" >&2; exit 2; }
allow=$(cd "$(dirname "$0")" && pwd)/pii-scan-allow.txt
[ -f "$allow" ] || { echo "허용 목록이 없습니다: scripts/pii-scan-allow.txt" >&2; exit 2; }
root=$(git -C "${1:-.}" rev-parse --show-toplevel) || exit 2
cd "$root"

program=$(cat <<'PERL'
use strict; use warnings;
use Encode qw(decode encode);

my %allow;
open(my $fh, '<', $ENV{PII_ALLOW}) or die "allow: $!";
while (<$fh>) {
    s/#.*//; s/\s+//g;
    next if $_ eq '';
    s/0+$// if /\./;
    $allow{$_} = 1;
}
close $fh;

my $octet = qr/\d{1,3}/;
my $private_ip = qr/10\.$octet|192\.168|172\.(?:1[6-9]|2\d|3[01])|100\.(?:6[4-9]|[7-9]\d|1[01]\d|12[0-7])/;

sub hit {
    my ($s) = @_;

    # 로컬 사용자 경로. /c·/mnt/c(Git Bash·WSL)나 -I 같은 옵션이 앞에 붙어도 찾고, 웹 주소의 경로는 뺀다.
    while ($s =~ m{(\S*?)/Users/([\w\x80-\xff-][\w.\x80-\xff-]*)}g) {
        return 1 unless $1 =~ m{https?://}i || $2 eq 'runner';
    }
    # home은 상대 경로(ui/home/…)에도 흔해서 경로가 시작하는 자리나 옵션 바로 뒤만 본다.
    while ($s =~ m{(?:(?<![\w.~-])|(?<![\w-])-[A-Za-z]+)/home/([\w\x80-\xff-][\w.\x80-\xff-]*)}g) {
        return 1 unless $1 eq 'runner';
    }
    return 1 if $s =~ m{\b[A-Za-z]:[\\/]+Users[\\/]+[\w\x80-\xff-]}i;

    while ($s =~ /(?<![\d.])((?:$private_ip)\.$octet\.$octet)(?!\d|\.\d)/g) {
        return 1 unless $1 =~ /^10\.0\.2\./;
    }

    return 1 if $s =~ /(?<![A-Za-z0-9])R\d[0-9A-Z]{9}(?![A-Za-z0-9])/;
    return 1 if $s =~ /(?<![A-Za-z0-9])adb-[A-Za-z0-9]{6,}-[A-Za-z0-9]{6}(?![A-Za-z0-9])/;
    while ($s =~ /(?:\badb\s+-s\s+|\bANDROID_SERIAL=)["']?([A-Za-z0-9][A-Za-z0-9._:-]{5,})/g) {
        my $serial = $1;
        return 1 if $serial =~ /\d/ && $serial !~ /^emulator-\d+$/;
    }

    while ($s =~ /(?<![A-Za-z0-9._%+-])([A-Za-z0-9._%+-]+)@((?:[A-Za-z0-9-]+\.)+[A-Za-z]{2,})/g) {
        my ($local, $domain) = ($1, lc $2);
        next if $local =~ /^(?:this|super|return|break|continue)$/;   # Kotlin 라벨(this@Foo.bar)
        next if $domain =~ /^\d+x\./;                                 # 그림 배율(icon@2x.png)
        next if $local =~ /^no-?reply$/i || $domain eq 'users.noreply.github.com';
        next if $domain =~ /(?:^|\.)example\.(?:com|org|net)$/ || $domain =~ /\.(?:invalid|test|example)$/;
        next if $local eq 'git' && $domain eq 'github.com';
        return 1;
    }

    while ($s =~ /(?<![\d.])((?:3[3-8]|12[4-9]|13[01])\.\d{3,})(?!\d|\.\d)/g) {
        (my $value = $1) =~ s/0+$//;
        next if $value !~ /\.\d{3,}$/ || $allow{$value};
        return 1;
    }
    return 0;
}

my $found = 0;
$/ = "\0";
my @files = <STDIN>;
chomp @files;
my $index = 0;
for my $file (@files) {
    $index++;
    my $shown = $file;
    if (hit($file)) {    # 이름에 값이 있으면 이름도 찍지 않는다
        $shown = "(이름을 가린 파일, git ls-files의 ${index}번째)";
        print "$shown:0\n";
        $found++;
    }
    my $text;
    if (-l $file) {
        $text = readlink $file;    # 링크는 가리키는 경로를 본다
    } elsif (-f $file) {
        open(my $in, '<:raw', $file) or die "$shown: $!";
        $text = do { local $/; <$in> };
        close $in;
    }
    next if !defined $text;
    $text = encode('UTF-8', decode('UTF-16', $text)) if $text =~ /^(?:\xff\xfe|\xfe\xff)/;
    next if index(substr($text, 0, 8000), "\0") >= 0;
    my $n = 0;
    for my $line (split /\n/, $text) {
        $n++;
        next unless hit($line);
        print "$shown:$n\n";
        $found++;
    }
}
exit($found ? 1 : 0);
PERL
)

set +e
git ls-files -z | PII_ALLOW=$allow perl -e "$program"
status=("${PIPESTATUS[@]}")
set -e
[ "${status[0]}" -eq 0 ] || exit 2
case ${status[1]} in
  0) echo "식별 정보로 보이는 값이 없습니다." ;;
  1)
    echo "위 줄에 식별 정보로 보이는 값이 있습니다(로컬 사용자 경로, 사설 IP, adb 시리얼, 이메일, 정밀 좌표)."
    echo "값을 지우거나 예시 값으로 바꾸세요. 공개 장소·지어낸 좌표면 scripts/pii-scan-allow.txt에 근거와 함께 적습니다(AGENTS.md \"식별 정보 검사\")."
    exit 1 ;;
  *) exit 2 ;;
esac
