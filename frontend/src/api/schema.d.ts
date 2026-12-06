// 생성 파일 (npm run api:sync). 손으로 고치지 않는다
export interface paths {
    "/api/teams/{team}/apps/{app}/strategy": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put: operations["change"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["connect"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/reconcile": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["reconcile"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/environments/{environment}/rollout/actions": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["act"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/environments/{environment}/rollback": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["rollback"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/builds": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["list"];
        put?: never;
        post: operations["run"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/builds/{number}/stop": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["stop"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/platform/tenants": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["tenants"];
        put?: never;
        post: operations["register"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/platform/tenants/{tenant}/reconcile": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["tenant"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/platform/tenants/{tenant}/apps/{app}/reconcile": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["app"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/platform/reconcile": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["reconcileAll"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/members": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["members"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/images": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["list_1"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/environments/{environment}/runtime": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["status"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/environments/{environment}/runtime/pods/{pod}/log": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["log"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/environments/{environment}/rollout": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["get"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/environments/{environment}/observe/traces": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["traces"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/environments/{environment}/observe/traces/{traceId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["trace"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/environments/{environment}/observe/panels": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["panels"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/environments/{environment}/observe/metrics/{panel}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["metric"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/environments/{environment}/observe/logs": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["logs"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/environments/{environment}/observe/deliveries/{commitSha}/comparison": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["comparison"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/environments/{environment}/observe/alerts": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["alerts"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/environments/{environment}/deliveries": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["list_2"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/environments/{environment}/deliveries/{commitSha}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["get_1"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/connection": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["connection"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/builds/{number}/log": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["log_1"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/builds/source": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["source"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/teams/{team}/apps/{app}/builds/queue/{queueId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["queue"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/platform/tenants/{tenant}/registration": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["registration"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/platform/tenant-registration/options": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["options"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/platform/alerts": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["list_3"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/me": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["me"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/me/permissions": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["permissions"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/apps": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["list_4"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
}
export type webhooks = Record<string, never>;
export interface components {
    schemas: {
        StrategyRequest: {
            strategy: string;
            preset: string | null;
            manualGate: boolean | null;
        };
        QuotaWarningResponse: {
            environment: string;
            kind: string;
            resource: string | null;
            required: string | null;
            available: string | null;
            reason: string | null;
        };
        StrategyChangeResponse: {
            strategy: string;
            twoStep: boolean;
            mode: string;
            gitopsCommit: string | null;
            pullRequestUrl: string | null;
            warnings: components["schemas"]["QuotaWarningResponse"][];
        };
        ConnectRequest: {
            app: string;
            sourceRepository: string;
            environments: string[];
            workloadType: string | null;
            /** Format: int32 */
            containerPort: number | null;
            autoDeploy: boolean | null;
        };
        ConnectResponse: {
            app: string;
            branch: string;
            pullRequestUrl: string;
        };
        FailureResponse: {
            step: string;
            code: string;
            message: string;
        };
        ReconcileResponse: {
            target: string;
            dryRun: boolean;
            changed: boolean;
            steps: components["schemas"]["StepResponse"][];
            failure: components["schemas"]["FailureResponse"] | null;
        };
        StepResponse: {
            step: string;
            outcome: string;
            detail: string | null;
        };
        RolloutActionRequest: {
            action: string;
        };
        RolloutActionResponse: {
            action: string;
            phaseBefore: string | null;
            phaseAfter: string | null;
            rollbackSuggested: boolean;
            rollbackTargetCommitSha: string | null;
            /** Format: int64 */
            rollbackTargetBuildNumber: number | null;
        };
        RollbackRequest: {
            targetCommitSha: string | null;
            /** Format: int64 */
            targetBuildNumber: number | null;
        };
        RollbackResponse: {
            targetCommitSha: string;
            /** Format: int64 */
            targetBuildNumber: number | null;
            mode: string;
            gitopsCommit: string | null;
            pullRequestUrl: string | null;
        };
        BuildQueuedResponse: {
            /** Format: int64 */
            queueId: number;
        };
        RegistrationRequest: {
            id: string | null;
            displayName: string | null;
            quotaPreset: string | null;
            targetClusters: string[] | null;
            gitopsRepository: boolean | null;
            teamAdmins: string[] | null;
            reason: string | null;
        };
        PullRequestResponse: {
            /** Format: int64 */
            number: number;
            url: string;
            state: string;
        };
        RegistrationResponse: {
            tenant: string;
            pullRequest: components["schemas"]["PullRequestResponse"];
        };
        ReconcileAllResponse: {
            dryRun: boolean;
            reports: components["schemas"]["ReconcileResponse"][];
            /** Format: int32 */
            failures: number;
        };
        MemberResponse: {
            kind: string;
            name: string;
            roles: string[];
            policies: string[];
        };
        RoleResponse: {
            name: string;
            inherits: string | null;
        };
        TeamMembersResponse: {
            team: string;
            policyRevision: string | null;
            teamGroup: string;
            members: components["schemas"]["MemberResponse"][];
            roles: components["schemas"]["RoleResponse"][];
        };
        CursorPageImageResponse: {
            items: components["schemas"]["ImageResponse"][];
            nextCursor: string | null;
        };
        ImageResponse: {
            digest: string;
            tags: string[];
            /** Format: date-time */
            pushedAt: string | null;
            /** Format: int64 */
            size: number;
            signed: boolean;
            sbom: boolean;
            vulnerabilities: components["schemas"]["VulnerabilitiesResponse"] | null;
        };
        VulnerabilitiesResponse: {
            status: string;
            /** Format: int32 */
            critical: number;
            /** Format: int32 */
            high: number;
            /** Format: int32 */
            medium: number;
            /** Format: int32 */
            low: number;
            /** Format: int32 */
            total: number;
        };
        ConditionResponse: {
            type: string;
            status: string;
            reason: string | null;
            message: string | null;
        };
        ContainerResponse: {
            name: string;
            image: string | null;
            ready: boolean;
            /** Format: int32 */
            restartCount: number;
            state: string;
            reason: string | null;
        };
        DeploymentResponse: {
            name: string;
            /** Format: int32 */
            replicas: number;
            /** Format: int32 */
            readyReplicas: number;
            /** Format: int32 */
            updatedReplicas: number;
            /** Format: int32 */
            availableReplicas: number;
            images: string[];
            revision: string | null;
            conditions: components["schemas"]["ConditionResponse"][];
        };
        EventResponse: {
            type: string | null;
            reason: string | null;
            message: string | null;
            objectKind: string | null;
            objectName: string | null;
            /** Format: int32 */
            count: number;
            /** Format: date-time */
            lastSeen: string | null;
        };
        PodResponse: {
            name: string;
            phase: string | null;
            node: string | null;
            /** Format: date-time */
            startedAt: string | null;
            owner: string | null;
            ready: boolean;
            /** Format: int32 */
            restarts: number;
            containers: components["schemas"]["ContainerResponse"][];
        };
        ReplicaSetResponse: {
            name: string;
            owner: string | null;
            revision: string | null;
            /** Format: int32 */
            replicas: number;
            /** Format: int32 */
            readyReplicas: number;
            images: string[];
            /** Format: date-time */
            createdAt: string | null;
        };
        RuntimeResponse: {
            deployments: components["schemas"]["DeploymentResponse"][];
            replicaSets: components["schemas"]["ReplicaSetResponse"][];
            pods: components["schemas"]["PodResponse"][];
            events: components["schemas"]["EventResponse"][];
        };
        SseEmitter: {
            /** Format: int64 */
            timeout: number;
        };
        RolloutResponse: {
            strategy: string;
            detached: boolean;
            phase: string | null;
            aborted: boolean;
            /** Format: int32 */
            currentStep: number | null;
            /** Format: int32 */
            totalSteps: number | null;
            weightSteps: number[] | null;
            /** Format: int32 */
            currentWeightStep: number | null;
            /** Format: int32 */
            canaryWeight: number | null;
            /** Format: int32 */
            routeCanaryWeight: number | null;
            trafficMismatch: boolean;
            routeNotReady: boolean;
            activeRevision: string | null;
            previewRevision: string | null;
            previewUrl: string | null;
            stableImage: string | null;
            canaryImage: string | null;
            /** Format: date-time */
            pausedSince: string | null;
            strategySwitch: components["schemas"]["StrategySwitchResponse"] | null;
        };
        StrategySwitchResponse: {
            stage: string;
            /** Format: date-time */
            requestedAt: string | null;
        };
        TraceListResponse: {
            items: components["schemas"]["TraceSummaryResponse"][];
        };
        TraceSummaryResponse: {
            traceId: string;
            rootName: string | null;
            /** Format: date-time */
            start: string;
            /** Format: int64 */
            durationMs: number | null;
        };
        SpanResponse: {
            spanId: string;
            parentSpanId: string | null;
            name: string;
            service: string | null;
            /** Format: date-time */
            start: string;
            /** Format: double */
            durationMs: number;
            error: boolean;
            attributes: {
                [key: string]: string;
            };
        };
        TraceResponse: {
            traceId: string;
            spans: components["schemas"]["SpanResponse"][];
            /** Format: int32 */
            hiddenSpans: number;
        };
        PanelInfoResponse: {
            id: string;
            title: string;
            unit: string;
            kind: string;
            available: boolean;
            reason: string | null;
        };
        PanelListResponse: {
            items: components["schemas"]["PanelInfoResponse"][];
        };
        MetricResponse: {
            panel: string;
            unit: string;
            /** Format: int64 */
            stepSeconds: number;
            series: components["schemas"]["MetricSeriesResponse"][];
        };
        MetricSeriesResponse: {
            name: string;
            points: number[][];
        };
        CursorPageLogLineResponse: {
            items: components["schemas"]["LogLineResponse"][];
            nextCursor: string | null;
        };
        LogLineResponse: {
            /** Format: date-time */
            time: string;
            pod: string | null;
            container: string | null;
            level: string | null;
            traceId: string | null;
            message: string;
            truncated: boolean;
        };
        AlertResponse: {
            fingerprint: string;
            alertname: string;
            severity: string | null;
            state: string;
            /** Format: date-time */
            startsAt: string;
            /** Format: date-time */
            endsAt: string | null;
            summary: string | null;
            cluster: string | null;
            namespace: string | null;
        };
        ComparisonResponse: {
            /** Format: date-time */
            deployedAt: string;
            /** Format: int64 */
            windowMinutes: number;
            afterComplete: boolean;
            signals: components["schemas"]["SignalResponse"][];
            alerts: components["schemas"]["AlertResponse"][];
        };
        SignalResponse: {
            id: string;
            unit: string;
            /** Format: double */
            before: number | null;
            /** Format: double */
            after: number | null;
        };
        CursorPageAlertResponse: {
            items: components["schemas"]["AlertResponse"][];
            nextCursor: string | null;
        };
        CursorPageDeliveryResponse: {
            items: components["schemas"]["DeliveryResponse"][];
            nextCursor: string | null;
        };
        DeliveryBuildResponse: {
            /** Format: int64 */
            number: number;
            result: string | null;
            /** Format: date-time */
            startedAt: string | null;
            /** Format: date-time */
            finishedAt: string | null;
        };
        DeliveryImageResponse: {
            digest: string;
            signed: boolean | null;
        };
        DeliveryResponse: {
            tenant: string;
            app: string;
            environment: string;
            commitSha: string;
            status: string;
            build: components["schemas"]["DeliveryBuildResponse"] | null;
            image: components["schemas"]["DeliveryImageResponse"] | null;
            gitops: components["schemas"]["GitOpsResponse"] | null;
            sync: components["schemas"]["SyncResponse"] | null;
            /** Format: date-time */
            deployedAt: string | null;
            /** Format: date-time */
            firstSeenAt: string;
            /** Format: date-time */
            updatedAt: string;
            rollout: components["schemas"]["RolloutResponse"] | null;
        };
        GitOpsResponse: {
            revision: string;
            /** Format: date-time */
            appliedAt: string;
        };
        SyncResponse: {
            revision: string;
            syncStatus: string;
            healthStatus: string;
            /** Format: date-time */
            observedAt: string;
        };
        ConnectionResponse: {
            app: string;
            state: string;
            pullRequestUrl: string | null;
            environments: string[];
            ciJob: boolean;
        };
        BuildResponse: {
            /** Format: int64 */
            number: number;
            sourceSha: string;
            result: string | null;
            /** Format: date-time */
            startedAt: string;
            /** Format: date-time */
            finishedAt: string | null;
        };
        CursorPageBuildResponse: {
            items: components["schemas"]["BuildResponse"][];
            nextCursor: string | null;
        };
        BuildSourceResponse: {
            ownJob: boolean;
            publishedBy: string | null;
        };
        QueueStatusResponse: {
            state: string;
            /** Format: int64 */
            buildNumber: number | null;
        };
        CursorPageTenantResponse: {
            items: components["schemas"]["TenantResponse"][];
            nextCursor: string | null;
        };
        TenantResponse: {
            tenant: string;
            gitopsRepository: string | null;
            environments: string[];
            /** Format: int32 */
            apps: number;
            state: string;
            pullRequestUrl: string | null;
        };
        NextActionResponse: {
            kind: string;
            label: string;
            href: string | null;
            command: string | null;
        };
        RegistrationStatusResponse: {
            tenant: string;
            state: string;
            pullRequest: components["schemas"]["PullRequestResponse"] | null;
            steps: components["schemas"]["RegistrationStepResponse"][];
        };
        RegistrationStepResponse: {
            key: string;
            status: string;
            detail: string | null;
            actions: components["schemas"]["NextActionResponse"][];
        };
        QuotaPresetResponse: {
            name: string;
            pods: string;
            requestsCpu: string;
            requestsMemory: string;
            limitsMemory: string;
        };
        RegistrationOptionsResponse: {
            /** Format: int32 */
            idMaxLength: number;
            quotaPresets: components["schemas"]["QuotaPresetResponse"][];
            targetClusters: string[];
        };
        MeResponse: {
            subject: string;
            username: string;
            teams: string[];
            platformRoles: string[];
            environments: {
                [key: string]: string;
            };
        };
        PermissionsResponse: {
            subject: string;
            teams: string[];
            policyRevision: string | null;
            /** Format: int32 */
            ttlSeconds: number;
            products: {
                [key: string]: boolean;
            };
            resources: components["schemas"]["ResourcePermissionsResponse"][];
        };
        ResourcePermissionsResponse: {
            resource: string;
            allowed: string[];
            denied: string[];
        };
        AppEnvironmentResponse: {
            environment: string;
            syncStatus: string;
            healthStatus: string;
            deployEnv: boolean;
            awaitingFirstDeploy: boolean;
        };
        AppResponse: {
            tenant: string;
            app: string;
            environments: components["schemas"]["AppEnvironmentResponse"][];
        };
        CursorPageAppResponse: {
            items: components["schemas"]["AppResponse"][];
            nextCursor: string | null;
        };
    };
    responses: never;
    parameters: never;
    requestBodies: never;
    headers: never;
    pathItems: never;
}
export type $defs = Record<string, never>;
export interface operations {
    change: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                team: string;
                app: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["StrategyRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["StrategyChangeResponse"];
                };
            };
        };
    };
    connect: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                team: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ConnectRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ConnectResponse"];
                };
            };
        };
    };
    reconcile: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                team: string;
                app: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ReconcileResponse"];
                };
            };
        };
    };
    act: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                team: string;
                app: string;
                environment: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["RolloutActionRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["RolloutActionResponse"];
                };
            };
        };
    };
    rollback: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                team: string;
                app: string;
                environment: string;
            };
            cookie?: never;
        };
        requestBody?: {
            content: {
                "application/json": components["schemas"]["RollbackRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["RollbackResponse"];
                };
            };
        };
    };
    list: {
        parameters: {
            query?: {
                limit?: number;
            };
            header?: never;
            path: {
                team: string;
                app: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["CursorPageBuildResponse"];
                };
            };
        };
    };
    run: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                team: string;
                app: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["BuildQueuedResponse"];
                };
            };
        };
    };
    stop: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                team: string;
                app: string;
                number: number;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content?: never;
            };
        };
    };
    tenants: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["CursorPageTenantResponse"];
                };
            };
        };
    };
    register: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["RegistrationRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["RegistrationResponse"];
                };
            };
        };
    };
    tenant: {
        parameters: {
            query?: {
                dryRun?: boolean;
            };
            header?: never;
            path: {
                tenant: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ReconcileResponse"];
                };
            };
        };
    };
    app: {
        parameters: {
            query?: {
                dryRun?: boolean;
            };
            header?: never;
            path: {
                tenant: string;
                app: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ReconcileResponse"];
                };
            };
        };
    };
    reconcileAll: {
        parameters: {
            query?: {
                dryRun?: boolean;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ReconcileAllResponse"];
                };
            };
        };
    };
    members: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                team: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["TeamMembersResponse"];
                };
            };
        };
    };
    list_1: {
        parameters: {
            query?: {
                limit?: number;
                cursor?: string;
            };
            header?: never;
            path: {
                team: string;
                app: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["CursorPageImageResponse"];
                };
            };
        };
    };
    status: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                team: string;
                app: string;
                environment: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["RuntimeResponse"];
                };
            };
        };
    };
    log: {
        parameters: {
            query?: {
                container?: string;
                tail?: number;
                follow?: boolean;
            };
            header?: never;
            path: {
                team: string;
                app: string;
                environment: string;
                pod: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "text/event-stream": components["schemas"]["SseEmitter"];
                };
            };
        };
    };
    get: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                team: string;
                app: string;
                environment: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["RolloutResponse"];
                };
            };
        };
    };
    traces: {
        parameters: {
            query?: {
                from?: string;
                to?: string;
                minDurationMs?: number;
                errorsOnly?: boolean;
                limit?: number;
            };
            header?: never;
            path: {
                team: string;
                app: string;
                environment: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["TraceListResponse"];
                };
            };
        };
    };
    trace: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                team: string;
                app: string;
                environment: string;
                traceId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["TraceResponse"];
                };
            };
        };
    };
    panels: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                team: string;
                app: string;
                environment: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["PanelListResponse"];
                };
            };
        };
    };
    metric: {
        parameters: {
            query?: {
                from?: string;
                to?: string;
            };
            header?: never;
            path: {
                team: string;
                app: string;
                environment: string;
                panel: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["MetricResponse"];
                };
            };
        };
    };
    logs: {
        parameters: {
            query?: {
                from?: string;
                to?: string;
                pod?: string;
                level?: string;
                q?: string;
                traceId?: string;
                limit?: number;
                cursor?: string;
            };
            header?: never;
            path: {
                team: string;
                app: string;
                environment: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["CursorPageLogLineResponse"];
                };
            };
        };
    };
    comparison: {
        parameters: {
            query?: {
                window?: string;
            };
            header?: never;
            path: {
                team: string;
                app: string;
                environment: string;
                commitSha: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ComparisonResponse"];
                };
            };
        };
    };
    alerts: {
        parameters: {
            query?: {
                state?: string;
                from?: string;
                to?: string;
                limit?: number;
                cursor?: string;
            };
            header?: never;
            path: {
                team: string;
                app: string;
                environment: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["CursorPageAlertResponse"];
                };
            };
        };
    };
    list_2: {
        parameters: {
            query?: {
                limit?: number;
                cursor?: string;
            };
            header?: never;
            path: {
                team: string;
                app: string;
                environment: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["CursorPageDeliveryResponse"];
                };
            };
        };
    };
    get_1: {
        parameters: {
            query?: {
                build?: number;
            };
            header?: never;
            path: {
                team: string;
                app: string;
                environment: string;
                commitSha: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["DeliveryResponse"];
                };
            };
        };
    };
    connection: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                team: string;
                app: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ConnectionResponse"];
                };
            };
        };
    };
    log_1: {
        parameters: {
            query?: never;
            header?: {
                "Last-Event-ID"?: string;
            };
            path: {
                team: string;
                app: string;
                number: number;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "text/event-stream": components["schemas"]["SseEmitter"];
                };
            };
        };
    };
    source: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                team: string;
                app: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["BuildSourceResponse"];
                };
            };
        };
    };
    queue: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                team: string;
                app: string;
                queueId: number;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["QueueStatusResponse"];
                };
            };
        };
    };
    registration: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                tenant: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["RegistrationStatusResponse"];
                };
            };
        };
    };
    options: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["RegistrationOptionsResponse"];
                };
            };
        };
    };
    list_3: {
        parameters: {
            query?: {
                cluster?: string;
                state?: string;
                limit?: number;
                cursor?: string;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["CursorPageAlertResponse"];
                };
            };
        };
    };
    me: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["MeResponse"];
                };
            };
        };
    };
    permissions: {
        parameters: {
            query?: {
                resource?: string[];
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["PermissionsResponse"];
                };
            };
        };
    };
    list_4: {
        parameters: {
            query?: {
                limit?: number;
                cursor?: string;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["CursorPageAppResponse"];
                };
            };
        };
    };
}
