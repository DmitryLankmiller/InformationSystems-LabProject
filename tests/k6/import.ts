import http from 'k6/http';
import { check, fail, sleep } from 'k6';
import { Counter, Trend } from 'k6/metrics';
import type { Options } from 'k6/options';

const url = (__ENV.BASE_URL || 'https://se.ifmo.ru/~s373305/is/api').replace(
    /\/$/,
    '',
);
const vus = Number(__ENV.VUS || 5);
const rowCount = Number(__ENV.ROWS || 3);
if (!Number.isSafeInteger(rowCount) || rowCount < 1)
    throw new Error('ROWS must be a positive integer');

const accepted = new Counter('responses_202');
const completed = new Counter('imports_success');
const importDuration = new Trend('import_to_success_ms', true);

export const options: Options = {
    scenarios: {
        imports: {
            executor: 'per-vu-iterations',
            vus,
            iterations: 1,
            maxDuration: __ENV.MAX_DURATION || '3m',
        },
    },
    setupTimeout: '2m',
    thresholds: {
        checks: ['rate==1'],
        http_req_failed: ['rate==0'],
        responses_202: [`count==${vus}`],
        imports_success: [`count==${vus}`],
    },
};

interface Data {
    prefix: string;
    x: number;
    startAt: number;
    users: { login: string; accessToken: string }[];
}
interface History {
    importStatus: string;
    userLogin: string;
    importedRowsCount: number | null;
    fileAvailable: boolean;
}
interface City {
    id: number;
    name: string;
    area: number;
    population: number;
    capital: boolean;
    coordinates: { x: number; y: number };
    governor: { name: string };
}
interface CityPage {
    content: City[];
    totalElements: number;
    hasNext: boolean;
}

export function setup(): Data {
    const prefix = `k6-import-${Date.now()}-${Math.floor(Math.random() * 10000)}`;
    const users = Array.from({ length: vus }, (_, index) => {
        const login = `${prefix}-${index}`;
        const password = `Password-${prefix}`;
        const response = http.post(
            `${url}/auth/register`,
            JSON.stringify({ login, password }),
            {
                headers: { 'Content-Type': 'application/json' },
            },
        );
        if (!check(response, { 'register: 201': (r) => r.status === 201 }))
            fail(`Registration failed: HTTP ${response.status}`);
        const accessToken = response.json('accessToken');
        if (typeof accessToken !== 'string' || !accessToken)
            fail('Registration did not issue an access token');
        return { login, accessToken };
    });
    return {
        prefix,
        users,
        x: -Math.floor(Math.random() * 1_000_000_000),
        startAt: Date.now() + 3000,
    };
}

export default function (data: Data) {
    const user = data.users[__VU - 1];
    const prefix = `${data.prefix}-${__VU}-`;
    const rows = Array.from({ length: rowCount }, (_, index) => ({
        name: `${prefix}${index}`,
        x: data.x - index,
        y: __VU,
        area: 10 + Math.floor(Math.random() * 1000),
        population: 1000 + Math.floor(Math.random() * 100_000),
        capital: Math.random() < 0.1,
        governorName: `${prefix}governor-${index}`,
    }));
    const csv = [
        'name,coordinates_x,coordinates_y,area,population,capital,governor_name',
        ...rows.map((row) =>
            [row.name, row.x, row.y, row.area, row.population, row.capital, row.governorName].join(','),
        ),
        '',
    ].join('\r\n');
    const params = {
        headers: { Authorization: `Bearer ${user.accessToken}` },
        redirects: 0,
        timeout: '15s',
    };

    sleep(Math.max(0, (data.startAt - Date.now()) / 1000));
    const started = Date.now();
    const response = http.post(
        `${url}/import/accept`,
        {
            import_csv: http.file(csv, 'cities.csv', 'text/csv'),
        },
        params,
    );
    accepted.add(Number(response.status === 202));
    if (!check(response, { 'upload: 202': (r) => r.status === 202 }))
        fail(`Upload failed: HTTP ${response.status}`);
    const id = response.json('id') as number;

    let history: History | null = null;
    for (let attempt = 0; attempt < 120; attempt++) {
        const polled = http.get(`${url}/import/history/${id}`, params);
        if (!check(polled, { 'history: 200': (r) => r.status === 200 }))
            fail('History unavailable');
        history = polled.json() as unknown as History;
        if (history.importStatus !== 'RUNNING') break;
        sleep(0.5);
    }
    completed.add(Number(history?.importStatus === 'SUCCESS'));
    if (history?.importStatus === 'SUCCESS')
        importDuration.add(Date.now() - started);
    check(history, {
        'import succeeded': (h) => h?.importStatus === 'SUCCESS',
        'owner and imported count match': (h) =>
            h?.userLogin === user.login && h.importedRowsCount === rowCount,
        'file available': (h) => h?.fileAvailable === true,
    });
    check(http.get(`${url}/import/history/${id}/file`, params), {
        'original CSV can be downloaded': (r) => r.status === 200 && r.body === csv,
    });

    const expected = new Map(rows.map((row) => [row.name, row]));
    let pageNumber = 1;
    let hasNext = true;
    let cityCount = 0;
    while (hasNext) {
        const page = listCities(prefix, pageNumber++);
        check(page, {
            'total matches CSV': (p) => p.totalElements === rowCount,
            'fields and relations match CSV': (p) =>
                p.content.every((city) => {
                    const row = expected.get(city.name);
                    return (
                        !!row &&
                        city.area === row.area &&
                        city.population === row.population &&
                        city.capital === row.capital &&
                        city.coordinates.x === row.x &&
                        city.coordinates.y === row.y &&
                        city.governor.name === row.governorName
                    );
                }),
        });
        cityCount += page.content.length;
        hasNext = page.hasNext;
    }
    check(cityCount, { 'whole batch saved': (count) => count === rowCount });
}

export function teardown(data: Data) {
    const cities: City[] = [];
    let page = 1;
    let hasNext = true;
    while (hasNext) {
        const result = listCities(data.prefix, page++);
        cities.push(
            ...result.content.filter((city) =>
                city.name.startsWith(data.prefix),
            ),
        );
        hasNext = result.hasNext;
    }
    for (const city of cities) {
        check(http.del(`${url}/cities/${city.id}`), {
            'cleanup: 204': (r) => r.status === 204,
        });
    }
}

function listCities(prefix: string, page: number): CityPage {
    const response = http.get(
        `${url}/cities?name=${encodeURIComponent(prefix)}&size=1000&page=${page}`,
    );
    if (!check(response, { 'cities: 200': (r) => r.status === 200 }))
        fail(`City list failed: HTTP ${response.status}`);
    return response.json() as unknown as CityPage;
}
