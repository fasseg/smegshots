package net.objecthunter.smegshots.jobs;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/jobs")
public class AdminJobController {

    private final JobRegistry jobs;

    public AdminJobController(final JobRegistry jobs) {
        this.jobs = jobs;
    }

    /** Background jobs: running, waiting, then finished ones newest first; never more than the registry's cap. */
    @GetMapping
    public List<JobDto> list() {
        return jobs.list();
    }
}
