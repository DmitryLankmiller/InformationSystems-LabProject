import http from 'k6/http';
import { check, fail, sleep } from 'k6';
import { Counter } from 'k6/metrics';
import type { Options } from 'k6/options';

const url = (__ENV.BASE_URL || 'https://se.ifmo.ru/~s373305/is/api').replace(
	/\/$/,
	'',
);
const vus = Number(__ENV.VUS || 5);
const accepted = new Counter('responses_202');
const rolledBack = new Counter('imports_failed');

export const options: Options = {
	scenarios: {
		rollback: {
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
		imports_failed: [`count==${vus}`],
	},
};

interface Data {
	prefix: string;
	x: number;
	startAt: number;
	accessTokens: string[];
}
interface History {
	importStatus: string;
	importedRowsCount?: number | null;
	errorMsg: string | null;
	fileAvailable: boolean;
}
interface City {
	id: number;
	name: string;
}

export function setup(): Data {
	const prefix = `k6-rollback-${Date.now()}-${Math.floor(Math.random() * 10000)}`;
	const accessTokens = Array.from({ length: vus }, (_, index) => {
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
		return accessToken;
	});
	return {
		prefix,
		accessTokens,
		x: -Math.floor(Math.random() * 1_000_000_000),
		startAt: Date.now() + 3000,
	};
}

export default function (data: Data) {
	const prefix = `${data.prefix}-${__VU}-`;
	const y = __VU * 10;
	// Two individually valid rows share one pair: the DB must reject the transaction.
	const csv = [
		'name,coordinates_x,coordinates_y,area,population,capital,governor_name',
		`${prefix}0,${data.x},${y},10,1000,false,${prefix}governor-0`,
		`${prefix}1,${data.x},${y},20,2000,false,${prefix}governor-1`,
		'',
	].join('\r\n');
	const params = {
		headers: { Authorization: `Bearer ${data.accessTokens[__VU - 1]}` },
		redirects: 0,
		timeout: '15s',
	};

	sleep(Math.max(0, (data.startAt - Date.now()) / 1000));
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
	rolledBack.add(Number(history?.importStatus === 'FAILED'));
	check(history, {
		'import failed': (h) => h?.importStatus === 'FAILED',
		'no imported count': (h) => h !== null && h.importedRowsCount == null,
		'file unavailable': (h) => h?.fileAvailable === false,
		'error explained': (h) =>
			typeof h?.errorMsg === 'string' && h.errorMsg.length > 0,
	});
	const file = http.get(`${url}/import/history/${id}/file`, {
		...params,
		responseCallback: http.expectedStatuses(404),
	});
	check(file, { 'rolled-back file: 404': (r) => r.status === 404 });
	const listed = http.get(`${url}/cities?name=${encodeURIComponent(prefix)}`);
	check(listed, {
		'cities: 200': (r) => r.status === 200,
		'no city from this file saved': (r) => r.json('totalElements') === 0,
	});
}

export function teardown(data: Data) {
	// Verify rollback of each coordinate pair after the concurrent imports finish.
	for (let index = 1; index <= data.accessTokens.length; index++) {
		const name = `${data.prefix}-${index}-probe`;
		const probe = http.post(
			`${url}/cities`,
			JSON.stringify({
				name,
				coordinates: { x: data.x, y: index * 10 },
				area: 10,
				population: 1000,
				capital: false,
				governor: { name },
			}),
			{ headers: { 'Content-Type': 'application/json' } },
		);
		check(probe, {
			'coordinates rolled back, create: 201': (r) => r.status === 201,
		});
	}

	const cities: City[] = [];
	let page = 1;
	let hasNext = true;
	while (hasNext) {
		const response = http.get(
			`${url}/cities?name=${encodeURIComponent(data.prefix)}&size=1000&page=${page++}`,
		);
		if (!check(response, { 'cleanup list: 200': (r) => r.status === 200 }))
			fail('Cleanup unavailable');
		const result = response.json() as unknown as {
			content: City[];
			hasNext: boolean;
		};
		cities.push(
			...result.content.filter((city) => city.name.startsWith(data.prefix)),
		);
		hasNext = result.hasNext;
	}
	for (const city of cities) {
		check(http.del(`${url}/cities/${city.id}`), {
			'cleanup: 204': (r) => r.status === 204,
		});
	}
}
