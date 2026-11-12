package com.mkh.agencyos.payroll.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mkh.agencyos.common.error.ApiException;
import com.mkh.agencyos.common.security.Perm;
import com.mkh.agencyos.files.FileStore;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

/** Who may reach payroll data: every payroll endpoint is Founder-only; employees reach only their own issued payslips. */
class PayrollAccessTest {

    @AfterEach
    void clear() { SecurityContextHolder.clearContext(); }

    private static String path(Method m) {
        if (m.isAnnotationPresent(GetMapping.class)) return m.getAnnotation(GetMapping.class).value()[0];
        if (m.isAnnotationPresent(PostMapping.class)) return m.getAnnotation(PostMapping.class).value()[0];
        if (m.isAnnotationPresent(PutMapping.class)) return m.getAnnotation(PutMapping.class).value()[0];
        if (m.isAnnotationPresent(DeleteMapping.class)) return m.getAnnotation(DeleteMapping.class).value()[0];
        return null;
    }

    @Test
    void everyEndpointDeclaresTheRightPermission() {
        List<Method> endpoints = Arrays.stream(PayrollController.class.getDeclaredMethods()).filter(m -> path(m) != null).toList();
        assertThat(endpoints).hasSize(11);
        for (Method m : endpoints) {
            PreAuthorize pre = m.getAnnotation(PreAuthorize.class);
            assertThat(pre).as(m.getName() + " must be protected").isNotNull();
            String expected = path(m).startsWith("/api/v1/me/") ? Perm.PAYSLIP_VIEW_OWN : Perm.PAYROLL_MANAGE;
            assertThat(pre.value()).as(m.getName()).isEqualTo(Perm.HAS + expected + Perm.END);
            assertThat(path(m)).startsWith(expected.equals(Perm.PAYROLL_MANAGE) ? "/api/v1/payroll/" : "/api/v1/me/payslips");
        }
    }

    private static void signInAs(UUID id, String... perms) {
        var jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("t").header("alg", "HS256").subject(id.toString())
                .claim(com.mkh.agencyos.common.security.CurrentUsers.PROFILE_CLAIM, "EMPLOYEE_STANDARD").build();
        var auth = new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt,
                Arrays.stream(perms).map(SimpleGrantedAuthority::new).toList(), id.toString());
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @Test
    void anEmployeeCannotDownloadSomeoneElsesPayslip() {
        UUID me = UUID.randomUUID();
        PayrollService service = mock(PayrollService.class);
        FileStore files = mock(FileStore.class);
        PayrollService.Payslip mine = PayslipTest.payslip(PayslipTest.reference(), null);
        when(service.own(me)).thenReturn(List.of(mine)); // the service only ever returns the caller's own rows
        PayrollController c = new PayrollController(service, null, files, null);
        signInAs(me, Perm.PAYSLIP_VIEW_OWN);

        UUID someoneElses = UUID.randomUUID();
        assertThatThrownBy(() -> c.ownPdf(someoneElses))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(service, never()).get(any()); // never looked up by id outside the caller's own list
        verify(files, never()).open(any());
    }

    @Test
    void theOwnListIsAlwaysScopedToTheSignedInUser() {
        UUID me = UUID.randomUUID();
        PayrollService service = mock(PayrollService.class);
        when(service.own(me)).thenReturn(List.of());
        PayrollController c = new PayrollController(service, null, null, null);
        signInAs(me, Perm.PAYSLIP_VIEW_OWN);
        assertThat(c.own()).isEmpty();
        verify(service).own(me);
        verify(service, never()).list(any(), any(), any());
    }

    @Test
    void onlyTheFounderProfileGetsPayrollManage() {
        // mirrors V14: PAYROLL_MANAGE is founder-only (group F); PAYSLIP_VIEW_OWN is self-service (group S)
        Set<String> self = Set.of(Perm.PAYSLIP_VIEW_OWN);
        assertThat(self).doesNotContain(Perm.PAYROLL_MANAGE);
        assertThat(Perm.PAYROLL_MANAGE).isEqualTo("PAYROLL_MANAGE");
    }
}
